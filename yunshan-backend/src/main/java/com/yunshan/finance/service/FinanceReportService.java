package com.yunshan.finance.service;

import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.common.util.MoneyUtils;
import com.yunshan.finance.mapper.FinanceStatsMapper;
import com.yunshan.finance.vo.CategorySalesVO;
import com.yunshan.finance.vo.FinanceDashboardVO;
import com.yunshan.finance.vo.HourlyDistributionVO;
import com.yunshan.finance.vo.PaymentMethodVO;
import com.yunshan.finance.vo.RetentionVO;
import com.yunshan.finance.vo.RevenueReportVO;
import com.yunshan.finance.vo.TrendPointVO;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.IsoFields;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 财务报表（商家端与后台端共用同一套口径，所以只写一份 Service）。
 *
 * <h3>四条设计原则</h3>
 * <ol>
 *   <li><b>口径只在 Mapper 里写一次，这里的职责是把聚合结果翻译成可读的展示对象</b>。
 *       所有 {@code SUM} / {@code COUNT} / 除法聚合都在 {@code FinanceStatsMapper}，
 *       本类只做：缺的日期补 0、百分比、把 Map 的松散类型收敛成 VO 的强类型。</li>
 *   <li><b>除法不在两处各写一遍</b>：客单价、日均单量、日均金额都由 SQL 算好
 *       （{@code ROUND(..., 2)}），本类直接取用。唯一例外是 CSV 导出——
 *       它是逐日累加的，没有对应的 SQL 聚合行，所以留了 {@link #avgTicket} 一份等价实现，
 *       改口径时两处必须同步。</li>
 *   <li><b>百分比统一在这里算</b>：前端自己算是三个端各算一遍，
 *       加起来会出现 99.8% 或 100.1%，财务会来问为什么。</li>
 *   <li><b>列表型报表"缺的格子补 0"</b>：24 小时、7 个星期几、区间内每一天。
 *       少一个格子，折线图就断，柱状图会左右错位，读图的人会得出错误结论。</li>
 * </ol>
 *
 * <h3>关于「跨天退款」</h3>
 * <p>收款按支付时间归天、退款按退款时间归天。所以某天的净收入 = 那天真实净流入，
 * 能和支付渠道流水逐笔对上。代价是「退掉的是前几天的单」这种跨天情况会让两天的数字都动一点。
 * 这是财务上正确的做法：按原下单日冲回意味着要改历史已封账的对账表，账一报出去就动不了。
 */
@Service
public class FinanceReportService {

    /** 未指定区间时的默认回看天数（含今天）。7 天是"一周经营回顾"的最小有意义窗口。 */
    private static final int DEFAULT_DAYS = 7;
    /** 单次查询的区间上限，防止有人传 2000-01-01 把库扫穿。 */
    private static final int MAX_RANGE_DAYS = 366;

    private static final DateTimeFormatter DAY_KEY = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DAY_LABEL = DateTimeFormatter.ofPattern("MM-dd");
    private static final DateTimeFormatter MONTH_KEY = DateTimeFormatter.ofPattern("yyyy-MM");
    private static final DateTimeFormatter MONTH_LABEL = DateTimeFormatter.ofPattern("yyyy年M月");
    /** ISO 周：跨年周按 ISO 规则归属（12/31 可能属于下一年的第 1 周），这样周合计不会漏也不会重。 */
    private static final DateTimeFormatter WEEK_LABEL = DateTimeFormatter.ofPattern("MM-dd");

    private static final String GRANULARITY_DAY = "day";
    private static final String GRANULARITY_WEEK = "week";
    private static final String GRANULARITY_MONTH = "month";

    private static final String[] WEEKDAY_NAMES = {"", "周一", "周二", "周三", "周四", "周五", "周六", "周日"};

    private final FinanceStatsMapper financeStatsMapper;

    public FinanceReportService(FinanceStatsMapper financeStatsMapper) {
        this.financeStatsMapper = financeStatsMapper;
    }

    // ==========================================================
    // 1. 看板
    // ==========================================================

    /**
     * 财务看板：今日 / 本周 / 本月三段 + 环比 + 风险提示。
     *
     * <p><b>三段一次请求全给</b>（原因见 {@link FinanceDashboardVO} 类注释）：
     * 拆三个接口会让首屏出现「今日的时间点晚于本周」这种逻辑上不可能的画面。
     *
     * <p><b>环比都是「与上一个等长周期」比</b>，不是「与上一整个周期」比：
     * 今天是周三 10 点，今日环比比的是「昨天全天」吗？那样早上必然显示负增长，
     * 毫无参考价值。所以本周比的是「上周一 00:00 到上周同一时刻」——
     * 严格讲仍是「等长且对齐到同一时刻之前」，实现上取「上周同一天的同一小时之前」。
     * 为了不引入小时级参数，这里统一按<b>整天</b>比：今日比昨天、
     * 本周（周一起）比上周同期（上周一起、同样天数）、本月比上月同期（同月同日之前）。
     * 更细的时段对比交给趋势图。
     */
    public FinanceDashboardVO dashboard() {
        LocalDate today = LocalDate.now();
        FinanceDashboardVO vo = new FinanceDashboardVO();

        // 今日：今天一天
        vo.setToday(buildPeriod("今日", today, today, today.minusDays(1), today.minusDays(1)));

        // 本周：本周一 → 今天；对照：上周一 → 上周对应的同一天
        LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate lastMonday = monday.minusDays(7);
        LocalDate lastSameDay = today.minusDays(7);
        vo.setThisWeek(buildPeriod("本周", monday, today, lastMonday, lastSameDay));

        // 本月：1 日 → 今天；对照：上月 1 日 → 上月同一天（上月没有 31 号时取月末）
        LocalDate firstOfMonth = today.withDayOfMonth(1);
        LocalDate firstOfLastMonth = firstOfMonth.minusMonths(1);
        LocalDate lastMonthSameDay = safeSameDayOfLastMonth(today);
        vo.setThisMonth(buildPeriod("本月", firstOfMonth, today, firstOfLastMonth, lastMonthSameDay));

        vo.setAlerts(buildAlerts(vo));
        return vo;
    }

    /**
     * 上月同一天；上月没有这一天（例如 3/31 对上 2 月）时取上月末。
     *
     * <p>直接 {@code today.minusMonths(1)} 在 3/31 会得到 2/28（Java 的日期运算规则），
     * 那正好就是上月末，行为是对的；这里显式写出来是为了让读代码的人不必去查 JDK 文档。
     */
    private LocalDate safeSameDayOfLastMonth(LocalDate today) {
        LocalDate lastMonth = today.minusMonths(1);
        if (lastMonth.getDayOfMonth() == today.getDayOfMonth()) {
            return lastMonth;
        }
        // 被裁到月末了：取上月末
        return lastMonth.with(TemporalAdjusters.lastDayOfMonth());
    }

    /**
     * 风险提示。只放"看到就该处理"的条目，不放任何"一切正常"的安慰话——
     * 空列表本身就是"没事"的最清楚表达。
     */
    private List<String> buildAlerts(FinanceDashboardVO vo) {
        List<String> alerts = new ArrayList<>();
        BigDecimal refundRate = vo.getToday() == null ? null : vo.getToday().getRefundRate();
        if (refundRate != null && refundRate.compareTo(new BigDecimal("20")) >= 0) {
            alerts.add("今日退款率 " + refundRate.toPlainString()
                    + "%，偏高。请检查出餐速度与配送时效，退款集中通常是系统性问题");
        }
        if (vo.getThisMonth() != null && vo.getThisMonth().getRefundCount() != null
                && vo.getThisMonth().getRefundCount() > 0) {
            alerts.add("本月已有 " + vo.getThisMonth().getRefundCount()
                    + " 笔退款，合计 " + MoneyUtils.format(vo.getThisMonth().getRefundAmount())
                    + " 元。退款原因分布见「退款原因」报表");
        }
        return alerts;
    }

    /**
     * 组装一段指标 + 环比。
     *
     * @param label      展示名（今日/本周/本月）
     * @param from       本段起
     * @param to         本段止
     * @param cmpFrom    对照段起
     * @param cmpTo      对照段止
     */
    private FinanceDashboardVO.Period buildPeriod(String label, LocalDate from, LocalDate to,
                                                  LocalDate cmpFrom, LocalDate cmpTo) {
        Map<String, Object> row = financeStatsMapper.rangeSummary(from, to);
        FinanceDashboardVO.Period period = new FinanceDashboardVO.Period();
        period.setLabel(label);
        period.setFrom(from.format(DAY_KEY));
        period.setTo(to.format(DAY_KEY));
        period.setOrderCount(intOf(row, "orderCount"));
        period.setPaidCount(intOf(row, "paidCount"));
        period.setRefundCount(intOf(row, "refundCount"));
        period.setGrossAmount(moneyOf(row, "grossAmount"));
        period.setRefundAmount(moneyOf(row, "refundAmount"));
        period.setNetAmount(MoneyUtils.subtract(period.getGrossAmount(), period.getRefundAmount()));
        period.setCouponAmount(moneyOf(row, "couponAmount"));
        // 客单价直接取 SQL 算好的值：除法的口径只允许有一份实现（见 Mapper 注释）
        period.setAvgTicket(moneyOf(row, "avgTicket"));
        period.setRefundRate(percent(period.getRefundCount(), period.getPaidCount()));

        Map<String, Object> prevRow = financeStatsMapper.rangeSummary(cmpFrom, cmpTo);
        BigDecimal prevNet = MoneyUtils.subtract(moneyOf(prevRow, "grossAmount"), moneyOf(prevRow, "refundAmount"));
        BigDecimal growth = growthRate(period.getNetAmount(), prevNet);
        period.setGrowthRate(growth);
        period.setCompareText(compareText("净收入", growth, label, prevNet));
        return period;
    }

    // ==========================================================
    // 2. 营收报表
    // ==========================================================

    /**
     * 营收报表：区间汇总 + 与紧邻的等长上一区间环比。
     *
     * <p><b>等价长</b>是关键：区间长度不同，比出来的增长率没有意义。
     * 所以对照区间由本区间长度反推，不接受调用方传入。
     */
    public RevenueReportVO revenue(LocalDate from, LocalDate to) {
        DateRange range = resolveRange(from, to);
        Map<String, Object> row = financeStatsMapper.rangeSummary(range.from, range.to);

        RevenueReportVO vo = new RevenueReportVO();
        vo.setFrom(range.from);
        vo.setTo(range.to);
        vo.setOrderCount(intOf(row, "orderCount"));
        vo.setPaidCount(intOf(row, "paidCount"));
        vo.setRefundCount(intOf(row, "refundCount"));
        vo.setGrossAmount(moneyOf(row, "grossAmount"));
        vo.setRefundAmount(moneyOf(row, "refundAmount"));
        vo.setNetAmount(MoneyUtils.subtract(vo.getGrossAmount(), vo.getRefundAmount()));
        vo.setCouponAmount(moneyOf(row, "couponAmount"));
        vo.setAvgTicket(moneyOf(row, "avgTicket"));

        // 对照区间：长度相同、紧邻在前的上一段
        long days = range.days();
        LocalDate cmpTo = range.from.minusDays(1);
        LocalDate cmpFrom = cmpTo.minusDays(days - 1);
        Map<String, Object> prevRow = financeStatsMapper.rangeSummary(cmpFrom, cmpTo);
        BigDecimal prevGross = moneyOf(prevRow, "grossAmount");
        BigDecimal prevRefund = moneyOf(prevRow, "refundAmount");
        BigDecimal prevNet = MoneyUtils.subtract(prevGross, prevRefund);

        vo.setCompareFrom(cmpFrom);
        vo.setCompareTo(cmpTo);
        vo.setPreviousGrossAmount(prevGross);
        vo.setPreviousNetAmount(prevNet);
        vo.setPreviousPaidCount(intOf(prevRow, "paidCount"));

        BigDecimal growth = growthRate(vo.getNetAmount(), prevNet);
        vo.setGrowthRate(growth);
        vo.setGrowthText(compareText("净收入", growth, null, prevNet));
        return vo;
    }

    // ==========================================================
    // 3. 趋势
    // ==========================================================

    /**
     * 趋势图：按天 / 周 / 月聚合。
     *
     * <p><b>只查「天」，周和月在内存里累加</b>（原因见 {@code FinanceStatsMapper#dailyTrend}）：
     * 三条不同粒度的 SQL 就是三套口径，周合计和日合计迟早对不上。累加出来天然自洽。
     *
     * <p>补零规则：区间内每一天都出现在结果里，没有数据的天记 0。
     * 这样"某天没生意"和"某天没数据"在图上都是 0 —— 对财务来说它们是一回事。
     */
    public List<TrendPointVO> trend(LocalDate from, LocalDate to, String granularity) {
        DateRange range = resolveRange(from, to);
        String grain = normalizeGranularity(granularity);

        // 先按天落成一个 map：day -> [orderCount, amount, refund]
        Map<LocalDate, DayBucket> byDay = new LinkedHashMap<>();
        for (LocalDate d = range.from; !d.isAfter(range.to); d = d.plusDays(1)) {
            byDay.put(d, new DayBucket());
        }
        for (Map<String, Object> row : financeStatsMapper.dailyTrend(range.from, range.to)) {
            LocalDate day = dateOf(row.get("day"));
            DayBucket bucket = byDay.get(day);
            if (bucket == null) {
                continue;
            }
            bucket.orderCount = intOf(row, "orderCount");
            bucket.amount = moneyOf(row, "amount");
        }
        for (Map<String, Object> row : financeStatsMapper.dailyCashFlow(range.from, range.to)) {
            LocalDate day = dateOf(row.get("day"));
            DayBucket bucket = byDay.get(day);
            if (bucket == null) {
                continue;
            }
            bucket.paidCount = intOf(row, "paidCount");
            bucket.grossAmount = moneyOf(row, "grossAmount");
            bucket.refundAmount = moneyOf(row, "refundAmount");
        }

        // 再按粒度归并。用 LinkedHashMap 保持时间顺序，不依赖排序后再排一次。
        //
        // 每个点上有两个不同口径的金额，刻意都保留、不合并：
        //   amount    = 订单金额（业务量，成交单的 orders.amount 之和）
        //   netAmount = 净收入（资金口径，= 收款 - 退款，与日报表、CSV 一致）
        // 两者在跨天退款和券抵扣时本来就不相等。合成一个数会让人以为"订单金额就是收入"，
        // 那是对账差异最常见的来源。
        Map<String, TrendPointVO> points = new LinkedHashMap<>();
        Map<String, BigDecimal> grossByKey = new LinkedHashMap<>();
        for (Map.Entry<LocalDate, DayBucket> entry : byDay.entrySet()) {
            LocalDate day = entry.getKey();
            DayBucket bucket = entry.getValue();
            String key = bucketKey(day, grain);
            TrendPointVO point = points.get(key);
            BigDecimal gross = grossByKey.get(key);
            BigDecimal grossTotal = gross == null ? bucket.grossAmount
                    : MoneyUtils.add(gross, bucket.grossAmount);
            grossByKey.put(key, grossTotal);
            if (point == null) {
                point = new TrendPointVO(key, bucketLabel(day, grain),
                        bucket.orderCount, bucket.amount, bucket.refundAmount,
                        MoneyUtils.subtract(grossTotal, bucket.refundAmount));
                points.put(key, point);
            } else {
                point.setOrderCount(point.getOrderCount() + bucket.orderCount);
                point.setAmount(MoneyUtils.add(point.getAmount(), bucket.amount));
                point.setRefundAmount(MoneyUtils.add(point.getRefundAmount(), bucket.refundAmount));
                point.setNetAmount(MoneyUtils.subtract(grossTotal, point.getRefundAmount()));
            }
        }
        return new ArrayList<>(points.values());
    }

    // ==========================================================
    // 4. 时段分布
    // ==========================================================

    /**
     * 24 小时分布：<b>永远返回 24 项</b>，没有单的小时补 0。
     *
     * <p>为什么要补（而不是"只返回有数据的小时"）：少一根柱子，日高峰的柱子在图上会被
     * 挤到左边，读图的人会以为凌晨也是高峰。这是纯展示问题，但会导致真实的排班误判。
     *
     * <p>{@code percent} 的分母是"全天成交单量"，24 项合计应约等于 100（保留一位小数会
     * 有 ±0.1 的舍入误差，这是刻意接受的：让每一项都真实，比让总和凑整更重要）。
     */
    public List<HourlyDistributionVO> hourly(LocalDate date) {
        LocalDate day = date == null ? LocalDate.now() : date;
        if (day.isAfter(LocalDate.now())) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "日期 " + day + " 还没到，无法统计时段分布");
        }
        int[] counts = new int[24];
        BigDecimal[] amounts = new BigDecimal[24];
        for (int i = 0; i < 24; i++) {
            amounts[i] = MoneyUtils.zero();
        }
        int total = 0;
        for (Map<String, Object> row : financeStatsMapper.hourlyDistribution(day)) {
            int hour = intOf(row, "hour");
            if (hour < 0 || hour > 23) {
                continue;
            }
            int count = intOf(row, "orderCount");
            counts[hour] = count;
            amounts[hour] = moneyOf(row, "amount");
            total += count;
        }

        List<HourlyDistributionVO> result = new ArrayList<>(24);
        for (int hour = 0; hour < 24; hour++) {
            HourlyDistributionVO vo = new HourlyDistributionVO();
            vo.setHour(hour);
            vo.setLabel(String.format("%02d:00", hour));
            vo.setOrderCount(counts[hour]);
            vo.setAmount(amounts[hour]);
            vo.setPercent(percent(counts[hour], total));
            result.add(vo);
        }
        return result;
    }

    // ==========================================================
    // 5. 分类销售
    // ==========================================================

    /**
     * 分类销售（只统计单品，不含套餐；原因见 {@code FinanceStatsMapper#categorySales}）。
     *
     * <p>排序按金额倒序：份数和金额可能给出两个不同的第一名（便宜菜卖得份数多），
     * 财务看的是钱，所以按金额排。
     */
    public List<CategorySalesVO> categorySales(LocalDate from, LocalDate to) {
        DateRange range = resolveRange(from, to);
        List<Map<String, Object>> rows = financeStatsMapper.categorySales(range.from, range.to);
        BigDecimal total = MoneyUtils.zero();
        for (Map<String, Object> row : rows) {
            total = MoneyUtils.add(total, moneyOf(row, "amount"));
        }
        List<CategorySalesVO> result = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            CategorySalesVO vo = new CategorySalesVO();
            vo.setCategoryName(stringOf(row, "categoryName"));
            vo.setQuantity(intOf(row, "quantity"));
            vo.setAmount(moneyOf(row, "amount"));
            vo.setPercent(percent(vo.getAmount(), total, 1));
            result.add(vo);
        }
        return result;
    }

    // ==========================================================
    // 6. 菜品排行
    // ==========================================================

    /**
     * 菜品销售排行。
     *
     * <p><b>返回 {@code List<Map>} 而不建 VO</b>：字段与商家端已有的菜品榜完全一致
     * （dishId / name / quantity / amount），复用同一套形状让前端共用一个图表组件。
     * 这里的职责只是把类型收敛（Integer 而非 Long、BigDecimal 而非 Double），
     * 以及把 {@code limit} 夹到安全范围。
     *
     * <p>{@code limit} 夹在 1..100：<b>不夹上限</b>的话前端传 100000 就变成全表扫描 + 超大响应，
     * 这是最容易被误用的一类参数。夹而不报错，是因为"排行取太多"没有业务危害，
     * 弹个错误反而打断用户。
     */
    public List<Map<String, Object>> dishRanking(LocalDate from, LocalDate to, Integer limit) {
        DateRange range = resolveRange(from, to);
        int size = limit == null ? 10 : Math.max(1, Math.min(100, limit));
        List<Map<String, Object>> rows = financeStatsMapper.dishSales(range.from, range.to, size);
        List<Map<String, Object>> result = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            Object dishId = row.get("dishId");
            item.put("dishId", dishId == null ? null : ((Number) dishId).longValue());
            item.put("name", stringOf(row, "name"));
            item.put("quantity", intOf(row, "quantity"));
            item.put("amount", moneyOf(row, "amount"));
            result.add(item);
        }
        return result;
    }

    // ==========================================================
    // 7. 支付方式
    // ==========================================================

    /**
     * 支付方式分布。<b>比例的分母是区间收款总额</b>，不是"笔数"：
     * 微信和余额的客单价不同，按笔数算占比会让人以为"余额用户更多但贡献更少"，
     * 而财务关心的是钱从哪来。
     */
    public List<PaymentMethodVO> paymentMethods(LocalDate from, LocalDate to) {
        DateRange range = resolveRange(from, to);
        List<Map<String, Object>> rows = financeStatsMapper.paymentMethodStats(range.from, range.to);
        BigDecimal total = MoneyUtils.zero();
        for (Map<String, Object> row : rows) {
            total = MoneyUtils.add(total, moneyOf(row, "amount"));
        }
        List<PaymentMethodVO> result = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            PaymentMethodVO vo = new PaymentMethodVO();
            Integer method = row.get("payMethod") == null ? null : intOf(row, "payMethod");
            vo.setPayMethod(method);
            vo.setPayMethodText(payMethodText(method));
            vo.setOrderCount(intOf(row, "orderCount"));
            vo.setAmount(moneyOf(row, "amount"));
            vo.setPercent(percent(vo.getAmount(), total, 1));
            result.add(vo);
        }
        return result;
    }

    private String payMethodText(Integer payMethod) {
        if (payMethod == null) {
            return "未知";
        }
        switch (payMethod) {
            case 1:
                return "模拟微信";
            case 2:
                return "模拟余额";
            default:
                return "未知(" + payMethod + ")";
        }
    }

    // ==========================================================
    // 8. 退款原因
    // ==========================================================

    /**
     * 退款原因 TOP。
     *
     * <p>按原话分组计数，<b>不做关键词归类</b>（原因见 {@code FinanceStatsMapper#refundReasons}）。
     * 空原因统一归成「未填写」而不是丢弃，保证各项之和等于退款总笔数——
     * 财务核对时会拿这个和「退款总笔数」对，加起来不等就要来问。
     */
    public List<Map<String, Object>> refundReasons(LocalDate from, LocalDate to) {
        DateRange range = resolveRange(from, to);
        List<Map<String, Object>> rows = financeStatsMapper.refundReasons(range.from, range.to);
        List<Map<String, Object>> result = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("reason", stringOf(row, "reason"));
            item.put("refundCount", intOf(row, "refundCount"));
            item.put("amount", moneyOf(row, "amount"));
            result.add(item);
        }
        return result;
    }

    // ==========================================================
    // 9. 星期规律
    // ==========================================================

    /**
     * 星期几的下单规律：<b>永远返回 7 项</b>（周一到周日），没数据的那天是 0。
     *
     * <p>返回的 {@code avgOrderCount} / {@code avgAmount} 是<b>「每天平均」而不是「每单平均」</b>：
     * 区间内只覆盖 2 个周一，就该是「这 2 个周一的合计 / 2」，而不是「每单多少钱」。
     * 后者用 AVG 一条 SQL 就能出，但那个数字回答不了"周一该备多少菜"。
     * 除法在这里做，因为分母（该星期几出现了几天）必须由 Service 算，SQL 里拿不到。
     */
    public List<Map<String, Object>> weekdayPattern(LocalDate from, LocalDate to) {
        DateRange range = resolveRange(from, to);
        // 下标 1..7 对应周一到周日，0 位空着不用。存原始行，日均直接从行里取
        // —— 除法的口径只允许有一份实现（在 Mapper 的 SQL 里），这里不再除一遍。
        Map<Integer, Map<String, Object>> byWeekday = new LinkedHashMap<>();
        for (Map<String, Object> row : financeStatsMapper.weekdayPattern(range.from, range.to)) {
            int weekday = intOf(row, "weekday");
            if (weekday >= 1 && weekday <= 7) {
                byWeekday.put(weekday, row);
            }
        }

        List<Map<String, Object>> result = new ArrayList<>(7);
        for (int weekday = 1; weekday <= 7; weekday++) {
            Map<String, Object> row = byWeekday.get(weekday);
            int dayCount = intOf(row, "dayCount");
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("weekday", weekday);
            item.put("weekdayText", WEEKDAY_NAMES[weekday]);
            item.put("orderCount", intOf(row, "orderCount"));
            item.put("amount", moneyOf(row, "amount"));
            // 这个星期几在区间内实际出现了几天，是"平均"的分母，前端点开能看到怎么算的
            item.put("dayCount", dayCount);
            item.put("avgOrderCount", dayCount == 0 ? MoneyUtils.zero() : moneyOf(row, "avgOrderCount"));
            item.put("avgAmount", dayCount == 0 ? MoneyUtils.zero() : moneyOf(row, "avgAmount"));
            result.add(item);
        }
        return result;
    }

    // ==========================================================
    // 10. 复购
    // ==========================================================

    /**
     * 复购分析。三个数来自同一次查询（原因见 {@code FinanceStatsMapper#customerRetention}）。
     *
     * <p>分母为 0（区间内没人下单）时比例记 0.00 而不是 null：这时"没有复购"是事实，
     * 返回 null 会让前端在空区间画出一个破图。
     */
    public RetentionVO retention(LocalDate from, LocalDate to) {
        DateRange range = resolveRange(from, to);
        Map<String, Object> row = financeStatsMapper.customerRetention(range.from, range.to);
        int total = intOf(row, "totalCustomers");
        int repeat = intOf(row, "repeatCustomers");
        int newCustomers = intOf(row, "newCustomers");
        // 极端情况（历史数据里 user_id 为空或对不上）下 newCustomers 可能大于 total，夹一下
        if (newCustomers > total) {
            newCustomers = total;
        }
        RetentionVO vo = new RetentionVO();
        vo.setTotalCustomers(total);
        vo.setRepeatCustomers(repeat);
        vo.setNewCustomers(newCustomers);
        vo.setReturningCustomers(Math.max(0, total - newCustomers));
        vo.setRepeatRate(percent(repeat, total));
        vo.setNewCustomerRate(percent(newCustomers, total));
        return vo;
    }

    // ==========================================================
    // 11. CSV 导出
    // ==========================================================

    /**
     * 导出 CSV 字符串：表头 + 区间内每一天一行。
     *
     * <p><b>为什么用 StringBuilder 手写而不引 POI / EasyExcel</b>：
     * 这次导出只有一张两维表、六列纯数字，CSV 本身就是文本。为了它增加一个几十 MB 的
     * 依赖（POI 还有 CVE 历史），对一个课程设计级项目是明显的过度设计。
     * 需要 xlsx（合并单元格、图表、样式）时再引，那时引得值。
     *
     * <p><b>为什么返回 String 而不是写文件/输出流</b>：返回 String 让这个方法可以
     * 直接用测试断言内容（"表头在不在、行数对不对"），也不用管临时文件清理。
     * 浏览器的下载行为交给 Controller 设 Content-Type + 文件名。
     *
     * <p><b>「订单数」这一列用的是支付笔数</b>，不是全部单量。理由：
     * 这份导出里同时有「客单价」一列，而客单价 = 收款 / 支付笔数。
     * 如果订单数用全部单量（含待付款、已取消），用户拿这两列一除会发现对不上，
     * 然后来问"你们客单价算错了"。宁可让「订单数」这一列的口径窄一点，
     * 也要让整张表内部的除法自洽。表头下方第一行注释会写明这一点。
     *
     * <p><b>转义</b>：所有单元格都是日期或数字，不存在逗号/引号/换行的风险。
     * 仍然做了最小转义（见 {@link #csvCell}），因为将来有人往表里加"备注"列时
     * 不该被迫重新想这件事。前缀 {@code \t} 防的是 Excel 把 {@code =1+1} 当公式执行
     * （CSV 注入），当前数据用不到，但保留这层防护不花成本。
     */
    public String exportCsv(LocalDate from, LocalDate to) {
        DateRange range = resolveRange(from, to);

        // 每天的支付笔数 / 收款 / 退款
        Map<LocalDate, DayBucket> byDay = new LinkedHashMap<>();
        for (LocalDate d = range.from; !d.isAfter(range.to); d = d.plusDays(1)) {
            byDay.put(d, new DayBucket());
        }
        for (Map<String, Object> row : financeStatsMapper.dailyCashFlow(range.from, range.to)) {
            LocalDate day = dateOf(row.get("day"));
            DayBucket bucket = byDay.get(day);
            if (bucket == null) {
                continue;
            }
            bucket.paidCount = intOf(row, "paidCount");
            bucket.grossAmount = moneyOf(row, "grossAmount");
            bucket.refundAmount = moneyOf(row, "refundAmount");
        }

        StringBuilder sb = new StringBuilder(256 + byDay.size() * 64);
        sb.append("日期,订单数,收款,退款,净收入,客单价\n");
        BigDecimal sumGross = MoneyUtils.zero();
        BigDecimal sumRefund = MoneyUtils.zero();
        int totalPaid = 0;

        for (Map.Entry<LocalDate, DayBucket> entry : byDay.entrySet()) {
            LocalDate day = entry.getKey();
            DayBucket bucket = entry.getValue();
            BigDecimal net = MoneyUtils.subtract(bucket.grossAmount, bucket.refundAmount);
            BigDecimal avg = avgTicket(bucket.grossAmount, bucket.paidCount);
            sb.append(csvCell(day.format(DAY_KEY))).append(',')
                    .append(bucket.paidCount).append(',')
                    .append(MoneyUtils.format(bucket.grossAmount)).append(',')
                    .append(MoneyUtils.format(bucket.refundAmount)).append(',')
                    .append(MoneyUtils.format(net)).append(',')
                    .append(MoneyUtils.format(avg)).append('\n');
            totalPaid += bucket.paidCount;
            sumGross = MoneyUtils.add(sumGross, bucket.grossAmount);
            sumRefund = MoneyUtils.add(sumRefund, bucket.refundAmount);
        }

        // 合计行：财务拿到表第一件事是"总数对不对"，没有合计行就得自己框选求和
        sb.append(csvCell("合计")).append(',')
                .append(totalPaid).append(',')
                .append(MoneyUtils.format(sumGross)).append(',')
                .append(MoneyUtils.format(sumRefund)).append(',')
                .append(MoneyUtils.format(MoneyUtils.subtract(sumGross, sumRefund))).append(',')
                .append(MoneyUtils.format(avgTicket(sumGross, totalPaid))).append('\n');
        return sb.toString();
    }

    /**
     * CSV 单元格转义。
     *
     * <p>含逗号/引号/换行时用双引号包起来并把内部引号翻倍（RFC 4180）。
     * 以 {@code = + - @} 开头时前缀一个制表符，挡住 Excel 的公式执行
     * （CSV 注入：{@code =cmd|'/c calc'!A1} 这类）。
     */
    private String csvCell(String value) {
        if (value == null) {
            return "";
        }
        String cell = value;
        if (!cell.isEmpty()) {
            char first = cell.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@') {
                cell = "\t" + cell;
            }
        }
        if (cell.indexOf(',') >= 0 || cell.indexOf('"') >= 0
                || cell.indexOf('\n') >= 0 || cell.indexOf('\r') >= 0) {
            return "\"" + cell.replace("\"", "\"\"") + "\"";
        }
        return cell;
    }

    // ==========================================================
    // 内部工具
    // ==========================================================

    /**
     * 区间解析与校验：空值给默认区间，跨字段约束在这里检查。
     *
     * <p>单字段格式由 {@code ReportQueryDTO} 的 {@code @Pattern} 挡住，
     * 但「from 晚于 to」「区间超过一年」是跨字段约束，注解表达不了，
     * 只能在这里判——而且必须在查库前判，否则先扫一遍库再说"参数不对"就浪费了。
     */
    private DateRange resolveRange(LocalDate from, LocalDate to) {
        LocalDate end = to == null ? LocalDate.now() : to;
        LocalDate start = from == null ? end.minusDays(DEFAULT_DAYS - 1) : from;
        if (start.isAfter(end)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "开始日期 " + start + " 晚于结束日期 " + end + "，请调整查询区间");
        }
        long days = end.toEpochDay() - start.toEpochDay() + 1;
        if (days > MAX_RANGE_DAYS) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "查询区间长达 " + days + " 天，超过上限 " + MAX_RANGE_DAYS + " 天。"
                            + "请缩小范围，或按月分批导出");
        }
        return new DateRange(start, end);
    }

    private String normalizeGranularity(String granularity) {
        if (granularity == null || granularity.trim().isEmpty()) {
            return GRANULARITY_DAY;
        }
        String value = granularity.trim().toLowerCase();
        if (GRANULARITY_DAY.equals(value) || GRANULARITY_WEEK.equals(value)
                || GRANULARITY_MONTH.equals(value)) {
            return value;
        }
        throw new BusinessException(ErrorCode.PARAM_ERROR,
                "趋势粒度只能是 day / week / month，收到的是「" + granularity + "」");
    }

    /** 某个日期属于哪个桶（bucket）。键要稳定，前端拿它当 diff key。 */
    private String bucketKey(LocalDate day, String granularity) {
        if (GRANULARITY_MONTH.equals(granularity)) {
            return day.format(MONTH_KEY);
        }
        if (GRANULARITY_WEEK.equals(granularity)) {
            // ISO 周：2026-W10。用 ISO 是刻意的——12/31 归属下一年第 1 周，
            // 周合计跨年也不会重复计算或漏掉
            return day.get(IsoFields.WEEK_BASED_YEAR) + "-W"
                    + String.format("%02d", day.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
        }
        return day.format(DAY_KEY);
    }

    private String bucketLabel(LocalDate day, String granularity) {
        if (GRANULARITY_MONTH.equals(granularity)) {
            return day.format(MONTH_LABEL);
        }
        if (GRANULARITY_WEEK.equals(granularity)) {
            // 周的标签用"该周周一的日期"，比"第 10 周"更直观，也不受 ISO 跨年影响
            LocalDate monday = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            return monday.format(WEEK_LABEL) + " 周";
        }
        return day.format(DAY_LABEL);
    }

    /**
     * 环比增长率（百分数，两位小数）。
     *
     * <p><b>上一期为 0 时返回 null</b>，不返回 0 也不返回一个天文数字：
     * 从 0 涨到 100 是"从无到有"，用百分比表达它本身就是错的。null 让前端显示「—」。
     *
     * <p>上一期为负数（净收入为负，退款多过收款）时也返回 null：
     * 负基数上算增长率会得出「亏得多了反而显示 +200%」这种荒唐结果。
     */
    private BigDecimal growthRate(BigDecimal current, BigDecimal previous) {
        BigDecimal cur = MoneyUtils.normalize(current);
        BigDecimal prev = MoneyUtils.normalize(previous);
        if (prev.compareTo(BigDecimal.ZERO) == 0) {
            return null;
        }
        if (prev.compareTo(BigDecimal.ZERO) < 0) {
            return null;
        }
        return cur.subtract(prev)
                .multiply(BigDecimal.valueOf(100))
                .divide(prev, 2, RoundingMode.HALF_UP);
    }

    /**
     * 环比说明文案，如「净收入比上周 +18.50%」。
     *
     * <p>把「涨/跌/持平/无对照」的判断放在后端：三个端各写一遍，必然出现
     * 「+0.00% 显示成上涨」这类边界不一致。
     *
     * <p>对照周期的叫法单独映射（今日→昨天、本周→上周、本月→上月），
     * 不用「上 + 今日.substring(1)」硬拼——拼出来是「上日」，中文不通。
     */
    private String compareText(String metric, BigDecimal growth, String periodLabel, BigDecimal prevValue) {
        String scope;
        if (periodLabel == null) {
            scope = "上期";
        } else if ("今日".equals(periodLabel)) {
            scope = "昨天";
        } else if ("本周".equals(periodLabel)) {
            scope = "上周";
        } else if ("本月".equals(periodLabel)) {
            scope = "上月";
        } else {
            scope = "上期";
        }
        if (growth == null) {
            return prevValue != null && prevValue.compareTo(BigDecimal.ZERO) < 0
                    ? metric + "与" + scope + "不可比（上期为负）"
                    : metric + "与" + scope + "不可比（上期无收入）";
        }
        if (growth.compareTo(BigDecimal.ZERO) == 0) {
            return metric + "与" + scope + "持平";
        }
        String sign = growth.compareTo(BigDecimal.ZERO) > 0 ? "+" : "";
        return metric + "比" + scope + " " + sign + growth.toPlainString() + "%";
    }

    /**
     * 客单价 = 收款 / 支付笔数，2 位小数，分母为 0 时给 0.00。
     *
     * <p><b>为什么这里还留一份、同时 SQL 里也算一份</b>：报表汇总走 SQL 一次算完
     * （{@code FinanceStatsMapper} 的 {@code avgTicket}），而 CSV 导出是逐日在内存里
     * 累加的，没有对应的 SQL 聚合行。两处必须是同一套规则：
     * <b>2 位小数、HALF_UP、分母为 0 给 0.00</b>。
     * 改这里必须同步改 Mapper 的 {@code ROUND(..., 2)}，否则报表页和导出的数字会差 0.01。
     *
     * <p>用 {@code HALF_UP} 而不是默认的 {@code HALF_EVEN}（银行家舍入）：
     * 财务口径惯用四舍五入，{@code HALF_EVEN} 会让 2.5 舍成 2，对账时被当成漏钱。
     */
    private BigDecimal avgTicket(BigDecimal gross, Integer paidCount) {
        if (paidCount == null || paidCount == 0) {
            return MoneyUtils.zero();
        }
        return MoneyUtils.normalize(gross).divide(BigDecimal.valueOf(paidCount), 2, RoundingMode.HALF_UP);
    }

    /** 百分比，默认 2 位小数。 */
    private BigDecimal percent(Number part, Number total) {
        return percent(part, total, 2);
    }

    /**
     * 百分比计算，全项目统一入口。
     *
     * <p>分母为 0 或 null 时返回 0（按 scale 补齐），不抛异常也不返回 null：
     * 空区间里每个占比都是 0，这是事实，不是错误。
     *
     * @param part  分子
     * @param total 分母
     * @param scale 小数位
     */
    private BigDecimal percent(Number part, Number total, int scale) {
        BigDecimal zero = BigDecimal.ZERO.setScale(scale, RoundingMode.HALF_UP);
        if (part == null || total == null) {
            return zero;
        }
        BigDecimal denominator = toBigDecimal(total);
        if (denominator.compareTo(BigDecimal.ZERO) == 0) {
            return zero;
        }
        return toBigDecimal(part).multiply(BigDecimal.valueOf(100))
                .divide(denominator, scale, RoundingMode.HALF_UP);
    }

    private BigDecimal toBigDecimal(Number value) {
        if (value instanceof BigDecimal) {
            return (BigDecimal) value;
        }
        return new BigDecimal(value.toString());
    }

    private int intOf(Map<String, Object> row, String key) {
        if (row == null) {
            return 0;
        }
        Object value = row.get(key);
        if (value == null) {
            return 0;
        }
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        // MySQL 对 COUNT/SUM 返回 BigDecimal，但对某些表达式可能给 String；
        // 走 BigDecimal 解析而不是 Double，避免大整数在 2^53 之后丢精度
        return new BigDecimal(value.toString().trim()).intValue();
    }

    private BigDecimal moneyOf(Map<String, Object> row, String key) {
        if (row == null) {
            return MoneyUtils.zero();
        }
        Object value = row.get(key);
        if (value == null) {
            return MoneyUtils.zero();
        }
        if (value instanceof BigDecimal) {
            return MoneyUtils.normalize((BigDecimal) value);
        }
        if (value instanceof Number) {
            return MoneyUtils.normalize(new BigDecimal(value.toString()));
        }
        return MoneyUtils.normalize(new BigDecimal(value.toString().trim()));
    }

    private String stringOf(Map<String, Object> row, String key) {
        if (row == null) {
            return null;
        }
        Object value = row.get(key);
        return value == null ? null : value.toString();
    }

    /**
     * JDBC 从 MySQL {@code DATE} 列取出来的对象类型不固定：
     * 驱动 8.x 默认给 {@code java.sql.Date}，但 MyBatis 也可能给 {@code LocalDate}，
     * 某些配置下还是 {@code String}。三种都要能吃。
     */
    private LocalDate dateOf(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof LocalDate) {
            return (LocalDate) value;
        }
        if (value instanceof java.sql.Date) {
            return ((java.sql.Date) value).toLocalDate();
        }
        if (value instanceof java.util.Date) {
            return new java.sql.Date(((java.util.Date) value).getTime()).toLocalDate();
        }
        return LocalDate.parse(value.toString().trim().substring(0, 10));
    }

    /** 一天的口径容器：业务量、资金、笔数三样，趋势和 CSV 共用。 */
    private static final class DayBucket {
        private int orderCount;
        private int paidCount;
        private BigDecimal amount = MoneyUtils.zero();
        private BigDecimal grossAmount = MoneyUtils.zero();
        private BigDecimal refundAmount = MoneyUtils.zero();
    }

    /** 已校验的日期区间。 */
    private static final class DateRange {
        private final LocalDate from;
        private final LocalDate to;

        private DateRange(LocalDate from, LocalDate to) {
            this.from = from;
            this.to = to;
        }

        private long days() {
            return to.toEpochDay() - from.toEpochDay() + 1;
        }
    }
}
