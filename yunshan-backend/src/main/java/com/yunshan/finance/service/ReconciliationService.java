package com.yunshan.finance.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.common.util.MoneyUtils;
import com.yunshan.finance.entity.DailyReconciliation;
import com.yunshan.finance.mapper.DailyReconciliationMapper;
import com.yunshan.finance.mapper.FinanceStatsMapper;
import com.yunshan.finance.vo.DailyReconciliationVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 日对账：把每天的钱"冻"成一行，并支持封账、解封、核对。
 *
 * <h3>为什么要有这张冻起来的表</h3>
 * <p>报表口径会变（新加券、新加积分、退款归属调整）。如果每天都现算，口径一改，
 * 去年的报表跟着变，财务没法交差。冻下来之后，「上个月报出去的数」永远可复现。
 *
 * <h3>为什么封账之后不许重算</h3>
 * <p>账已经报了、税已经申了。此时偷偷重算会让「已提交的财报」和「系统里的数」不一致，
 * 而且没人知道曾经变过。所以 {@code locked = 1} 就是一条硬边界：
 * {@code buildDaily} 直接拒绝，连"算一遍看看"都不让（算完不写也有风险——
 * 有人会照着那个数字去改别的东西）。
 *
 * <p>这条约束<b>由 SQL 的 {@code WHERE locked = 0} 保证</b>，不是应用层先查后判断：
 * 两个人同时操作时，先查后判断挡不住（两人都查到 locked=0）。
 *
 * <h3>解封为什么留了口子</h3>
 * <p>因为真的会出错：口径写错、漏了某天的数据、支付流水补录。没有解封口子就只能改数据库，
 * 那更糟——改库不走代码，没人知道谁改的、为什么改。所以留
 * {@link #unlock}，并要求调用方说明原因（记进日志，见方法注释）。
 *
 * <h3>口径</h3>
 * <p>与 {@code FinanceStatsMapper} 完全一致：收款按 {@code pay_time} 归天、
 * 退款按 {@code refund_record.create_time} 归天、订单数按 {@code order_time} 归天。
 * {@link #verify} 就是用同一套查询重算一遍，拿结果与冻结行对比——所以它验的是
 * 「这行数据还对不对得上现在的库」，<b>不是</b>「当初的口径对不对」。
 */
@Service
public class ReconciliationService {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationService.class);

    private final DailyReconciliationMapper reconciliationMapper;
    private final FinanceStatsMapper financeStatsMapper;

    public ReconciliationService(DailyReconciliationMapper reconciliationMapper,
                                 FinanceStatsMapper financeStatsMapper) {
        this.reconciliationMapper = reconciliationMapper;
        this.financeStatsMapper = financeStatsMapper;
    }

    /**
     * 生成（或重算）某天的对账。
     *
     * <p>流程：先算 → 再更新未封账的行 → 更新不到就插入（首日）/ 判定为已封账。
     *
     * <p><b>为什么先 update 再 insert，而不是先 select 判断存不存在</b>：
     * 定时任务和多个人可能同时点「生成」。先 select 再分支，两个人都会走 insert，
     * 第二个撞 {@code uk_recon_date}——虽然能靠 catch 兜住，但那是把正常路径做成异常路径。
     * 反过来，先 update：存在且未封账就更新成功（1 行），不存在或已封账就返回 0，
     * 此时再回查一次区分这两种情况。正常路径零异常。
     *
     * @param date 业务日期，不能为空，也不能是未来（未来的账还没发生，算出来是 0 没有意义，
     *             而且会被误当成"已经对过账"）
     */
    @Transactional(rollbackFor = Exception.class)
    public DailyReconciliationVO buildDaily(LocalDate date) {
        assertBizDate(date);

        DailyReconciliation computed = compute(date, financeStatsMapper.dailySummary(date));

        int updated = reconciliationMapper.updateUnlocked(computed);
        if (updated == 1) {
            log.info("日对账已重算 bizDate={} 收款={} 退款={} 净收入={}",
                    date, computed.getGrossAmount(), computed.getRefundAmount(), computed.getNetAmount());
            return toVO(reconciliationMapper.selectByBizDate(date), Collections.<String>emptyList());
        }

        // 更新不到：要么这天还没生成过，要么已经封账
        DailyReconciliation existing = reconciliationMapper.selectByBizDate(date);
        if (existing != null) {
            throw lockedException(date);
        }

        try {
            reconciliationMapper.insert(computed);
        } catch (DuplicateKeyException e) {
            // 并发：另一个请求刚插进去。此时按"已存在"处理——如果它已封账就报封账，
            // 否则把这次的数覆盖上去（两个人同时生成同一天，结果应该一样）
            DailyReconciliation raced = reconciliationMapper.selectByBizDate(date);
            if (raced == null) {
                log.error("日对账插入冲突但回查不到 bizDate={}", date, e);
                throw new BusinessException(ErrorCode.SERVER_ERROR, "对账生成失败，请稍后重试");
            }
            if (raced.getLocked() != null && raced.getLocked() == 1) {
                throw lockedException(date);
            }
            reconciliationMapper.updateUnlocked(computed);
            log.info("日对账并发生成，已按先到者为准覆盖 bizDate={}", date);
        }
        log.info("日对账已生成 bizDate={} 订单数={} 收款={} 退款={} 净收入={}",
                date, computed.getOrderCount(), computed.getGrossAmount(),
                computed.getRefundAmount(), computed.getNetAmount());
        return toVO(reconciliationMapper.selectByBizDate(date), Collections.<String>emptyList());
    }

    /** 查某天的对账；没有生成过时返回 null（由 Controller 决定是 404 还是空对象）。 */
    public DailyReconciliationVO getDaily(LocalDate date) {
        assertBizDate(date);
        DailyReconciliation record = reconciliationMapper.selectByBizDate(date);
        if (record == null) {
            return null;
        }
        return toVO(record, Collections.<String>emptyList());
    }

    /**
     * 区间对账列表，按日期倒序（最近的在前）。
     *
     * <p><b>只返回已生成的日期</b>，不补空行。理由是"没生成"和"这天没生意"是两件事：
     * 补一行全 0 会让财务以为那天真的零收入，从而漏掉"忘了生成"这个真问题。
     * 需要知道哪些天没生成，用 {@link #verify} 或直接看列表缺口。
     */
    public List<DailyReconciliationVO> listRange(LocalDate from, LocalDate to) {
        LocalDate start = from == null ? LocalDate.now().minusDays(6) : from;
        LocalDate end = to == null ? LocalDate.now() : to;
        if (end.isBefore(start)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "结束日期不能早于开始日期，请调整查询区间");
        }
        List<DailyReconciliation> records = reconciliationMapper.selectList(
                new LambdaQueryWrapper<DailyReconciliation>()
                        .ge(DailyReconciliation::getBizDate, start)
                        .le(DailyReconciliation::getBizDate, end)
                        .orderByDesc(DailyReconciliation::getBizDate));
        List<DailyReconciliationVO> result = new ArrayList<>(records.size());
        for (DailyReconciliation record : records) {
            result.add(toVO(record, Collections.<String>emptyList()));
        }
        return result;
    }

    /**
     * 封账：把这一天锁定，之后不许重算。
     *
     * <p><b>封账前必须先有对账行</b>：封一个不存在的日期没有意义（封的是什么？）。
     * 这里要求先 {@link #buildDaily}，是因为封账的语义是"确认这一行是对的"，
     * 而不是"这一天不许再碰"。
     *
     * <p>返回封账后的行（含 {@code locked=1}），前端直接刷新状态。
     */
    @Transactional(rollbackFor = Exception.class)
    public DailyReconciliationVO lock(LocalDate date) {
        assertBizDate(date);
        DailyReconciliation existing = reconciliationMapper.selectByBizDate(date);
        if (existing == null) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "日期 " + date + " 还没有对账记录，不能封账。请先生成这一天的对账");
        }
        if (existing.getLocked() != null && existing.getLocked() == 1) {
            // 已经封过：幂等返回成功，不报错。重复点一次"封账"不该弹错误
            log.info("重复封账 bizDate={}，已封账，直接返回", date);
            return toVO(existing, Collections.<String>emptyList());
        }
        int rows = reconciliationMapper.lockByBizDate(date);
        if (rows != 1) {
            // 走到这里说明并发下别人刚封了。回读确认，已封就是成功
            DailyReconciliation latest = reconciliationMapper.selectByBizDate(date);
            if (latest == null || latest.getLocked() == null || latest.getLocked() != 1) {
                throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                        "封账未生效，请刷新后重试");
            }
        }
        log.info("封账 bizDate={}", date);
        return toVO(reconciliationMapper.selectByBizDate(date), Collections.<String>emptyList());
    }

    /**
     * 解封：{@code locked} 1 → 0，之后可以重算。
     *
     * <p><b>仅供管理员纠错用</b>。正常情况下账封了就不该再动；解封意味着
     * 「这家店这一天的财务数字要重报」，影响面远大于一次普通操作。
     *
     * <p><b>每次解封都要留记录</b>：这里没用 {@code operation_log}（那是商家端写操作的审计，
     * source 列的口径不同），而是用 {@code WARN} 级别日志带上操作人与理由。
     * 日志里固定包含 {@code bizDate / operatorId / reason} 三个字段，
     * 需要审计时 {@code grep "解封日对账"} 就能拉出全部解封记录。
     *
     * <p>为什么不做成"必须传理由否则拒绝"：那样管理员被卡住时的第一反应是把
     * {@code reason} 填成 "1"，等于没理由，还多了一次摩擦。这里改为
     * 理由为空时<b>补默认文案</b>并在返回值里回显，让日志永远有内容。
     *
     * @param date       要解封的日期
     * @param operatorId 操作的管理员 id（可为空，为空时记 "unknown"）
     * @param reason     解封原因，空则记「未填写」
     */
    @Transactional(rollbackFor = Exception.class)
    public DailyReconciliationVO unlock(LocalDate date, Long operatorId, String reason) {
        assertBizDate(date);
        DailyReconciliation existing = reconciliationMapper.selectByBizDate(date);
        if (existing == null) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "日期 " + date + " 还没有对账记录，没有可解封的对象");
        }
        if (existing.getLocked() == null || existing.getLocked() != 1) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "日期 " + date + " 没有封账，不需要解封");
        }
        int rows = reconciliationMapper.unlockByBizDate(date);
        if (rows != 1) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "解封未生效（可能已被他人解封），请刷新后重试");
        }
        String finalReason = (reason == null || reason.trim().isEmpty()) ? "未填写" : reason.trim();
        log.warn("解封日对账 bizDate={} operatorId={} reason={}",
                date, operatorId == null ? "unknown" : operatorId, finalReason);
        return toVO(reconciliationMapper.selectByBizDate(date), Collections.<String>emptyList());
    }

    /**
     * 核对：拿冻结的 {@code daily_reconciliation} 行，与实际库里的数据比一遍，返回差异明细。
     *
     * <p><b>为什么用同一套查询重算而不是另写一套校验 SQL</b>：另写一套意味着
     * 校验口径和报表口径是两段独立代码，两者迟早会分叉，而且分叉时"校验通过"反而是坏消息
     * （它只证明两个错的口径一致）。用同一套 {@code FinanceStatsMapper} 重算，
     * 能验出的正是"冻结值和现在的库对不对得上"——这才是核对要回答的问题。
     *
     * <p><b>差异用金额阈值判断，不用 equals</b>：{@code DECIMAL(12,2)} 取出来
     * 和 {@code BigDecimal} 计算的 scale 可能不同（0.50 vs 0.5），{@code equals} 会误报。
     * 统一 {@code MoneyUtils.normalize} 后 {@code compareTo}。
     *
     * <p>没有对账行时<b>不抛异常，而是返回一个空壳 + 一条提示</b>：
     * 「这天没生成过对账」是一个需要被看到的核对结论，不该变成一个 500。
     */
    public DailyReconciliationVO verify(LocalDate date) {
        assertBizDate(date);
        DailyReconciliation stored = reconciliationMapper.selectByBizDate(date);
        Map<String, Object> actualRow = financeStatsMapper.dailySummary(date);
        DailyReconciliation actual = compute(date, actualRow);

        DailyReconciliationVO vo = new DailyReconciliationVO();
        vo.setBizDate(date);
        vo.setActual(toActual(actual));

        List<String> diffs = new ArrayList<>();
        if (stored == null) {
            vo.setLocked(0);
            vo.setLockedText("未生成");
            // 用实际值填充展示字段，前端至少能看到"库里现在是什么样"
            fillFrom(vo, actual);
            diffs.add("日期 " + date + " 还没有对账记录，下面的数字是按当前库实时算出来的");
            vo.setDiffMessages(diffs);
            vo.setDiffCount(diffs.size());
            vo.setHasDiff(Boolean.TRUE);
            return vo;
        }

        fillFrom(vo, stored);
        compareInt(diffs, "订单总数", stored.getOrderCount(), actual.getOrderCount());
        compareInt(diffs, "已支付笔数", stored.getPaidCount(), actual.getPaidCount());
        compareInt(diffs, "退款笔数", stored.getRefundCount(), actual.getRefundCount());
        compareMoney(diffs, "收款总额", stored.getGrossAmount(), actual.getGrossAmount());
        compareMoney(diffs, "退款总额", stored.getRefundAmount(), actual.getRefundAmount());
        compareMoney(diffs, "净收入", stored.getNetAmount(), actual.getNetAmount());
        compareMoney(diffs, "券抵扣总额", stored.getCouponAmount(), actual.getCouponAmount());
        compareMoney(diffs, "客单价", stored.getAvgTicket(), actual.getAvgTicket());

        // 净收入自洽性检查：这一行的三个数自己得对得上。对不上说明写库时就有问题，
        // 和"库里数据变过"是两类不同的故障，所以单独一条提示。
        BigDecimal expectedNet = MoneyUtils.subtract(stored.getGrossAmount(), stored.getRefundAmount());
        if (!MoneyUtils.sameAmount(expectedNet, stored.getNetAmount())) {
            diffs.add("对账行自身不自洽：收款 " + MoneyUtils.format(stored.getGrossAmount())
                    + " - 退款 " + MoneyUtils.format(stored.getRefundAmount())
                    + " 应为 " + MoneyUtils.format(expectedNet)
                    + "，但记录里写的是 " + MoneyUtils.format(stored.getNetAmount())
                    + "。这一行可能被手工改过，请核对后重算");
        }

        vo.setDiffMessages(diffs);
        vo.setDiffCount(diffs.size());
        vo.setHasDiff(diffs.isEmpty() ? Boolean.FALSE : Boolean.TRUE);
        return vo;
    }

    // ---------------- 内部实现 ----------------

    /**
     * 把聚合结果转成待落库的实体。
     *
     * <p>这是「口径唯一实现」的落点：日对账、核对、报表三处都调它，
     * 净收入怎么减全项目只有这一份代码。
     *
     * <p><b>客单价不要在这里重算</b>：它由 {@code FinanceStatsMapper.dailySummary}
     * 的 {@code ROUND(SUM/COUNT, 2)} 给出，直接取用。同一个数字在两处各算一遍，
     * 迟早会出现 0.01 的差异 —— 而对账表最忌的就是"同一个指标两个值"。
     */
    private DailyReconciliation compute(LocalDate date, Map<String, Object> row) {
        DailyReconciliation record = new DailyReconciliation();
        record.setBizDate(date);
        int orderCount = intOf(row, "orderCount");
        int paidCount = intOf(row, "paidCount");
        int refundCount = intOf(row, "refundCount");
        BigDecimal gross = MoneyUtils.normalize(decimalOf(row, "grossAmount"));
        BigDecimal refund = MoneyUtils.normalize(decimalOf(row, "refundAmount"));
        BigDecimal coupon = MoneyUtils.normalize(decimalOf(row, "couponAmount"));

        record.setOrderCount(orderCount);
        record.setPaidCount(paidCount);
        record.setRefundCount(refundCount);
        record.setGrossAmount(gross);
        record.setRefundAmount(refund);
        // 净收入允许为负：某天退款多过收款是真实业务（例如大额退单集中处理）
        // 用 MoneyUtils 而不是 BigDecimal.subtract：这里必须保证 scale=2，
        // 否则 DECIMAL(12,2) 的列在不同驱动下可能被截断成 1 位
        record.setNetAmount(MoneyUtils.subtract(gross, refund));
        record.setCouponAmount(coupon);
        // 分母为 0 时 SQL 给的是 0（IFNULL 兜底），这里只做 scale 归一到 2 位
        record.setAvgTicket(MoneyUtils.normalize(decimalOf(row, "avgTicket")));
        return record;
    }

    /** 实体 → 展示对象。{@code diffs} 为空表示未做核对。 */
    private DailyReconciliationVO toVO(DailyReconciliation record, List<String> diffs) {
        DailyReconciliationVO vo = new DailyReconciliationVO();
        fillFrom(vo, record);
        vo.setCreateTime(record.getCreateTime());
        vo.setUpdateTime(record.getUpdateTime());
        vo.setLocked(record.getLocked() == null ? 0 : record.getLocked());
        vo.setLockedText(vo.getLocked() == 1 ? "已封账" : "未封账");
        vo.setDiffMessages(diffs);
        vo.setDiffCount(diffs.size());
        vo.setHasDiff(diffs.isEmpty() ? Boolean.FALSE : Boolean.TRUE);
        return vo;
    }

    private void fillFrom(DailyReconciliationVO vo, DailyReconciliation record) {
        vo.setBizDate(record.getBizDate());
        vo.setOrderCount(record.getOrderCount());
        vo.setPaidCount(record.getPaidCount());
        vo.setRefundCount(record.getRefundCount());
        vo.setGrossAmount(MoneyUtils.normalize(record.getGrossAmount()));
        vo.setRefundAmount(MoneyUtils.normalize(record.getRefundAmount()));
        vo.setNetAmount(MoneyUtils.normalize(record.getNetAmount()));
        vo.setCouponAmount(MoneyUtils.normalize(record.getCouponAmount()));
        vo.setAvgTicket(MoneyUtils.normalize(record.getAvgTicket()));
    }

    private DailyReconciliationVO.ActualSnapshot toActual(DailyReconciliation record) {
        DailyReconciliationVO.ActualSnapshot snapshot = new DailyReconciliationVO.ActualSnapshot();
        snapshot.setOrderCount(record.getOrderCount());
        snapshot.setPaidCount(record.getPaidCount());
        snapshot.setRefundCount(record.getRefundCount());
        snapshot.setGrossAmount(record.getGrossAmount());
        snapshot.setRefundAmount(record.getRefundAmount());
        snapshot.setNetAmount(record.getNetAmount());
        snapshot.setCouponAmount(record.getCouponAmount());
        snapshot.setAvgTicket(record.getAvgTicket());
        return snapshot;
    }

    private void compareInt(List<String> diffs, String label, Integer stored, Integer actual) {
        int a = stored == null ? 0 : stored;
        int b = actual == null ? 0 : actual;
        if (a != b) {
            diffs.add(label + "不一致：对账记录 " + a + "，当前库 " + b
                    + "（相差 " + (b - a) + "）");
        }
    }

    private void compareMoney(List<String> diffs, String label, BigDecimal stored, BigDecimal actual) {
        BigDecimal a = MoneyUtils.normalize(stored);
        BigDecimal b = MoneyUtils.normalize(actual);
        if (!MoneyUtils.sameAmount(a, b)) {
            diffs.add(label + "不一致：对账记录 " + MoneyUtils.format(a)
                    + "，当前库 " + MoneyUtils.format(b)
                    + "（相差 " + MoneyUtils.format(b.subtract(a)) + "）");
        }
    }

    private BusinessException lockedException(LocalDate date) {
        return new BusinessException(ErrorCode.BUSINESS_ERROR,
                "日期 " + date + " 已经封账，不能再重算。"
                        + "确需修改请先在后台解封，并说明原因");
    }

    /**
     * 日期合法性：不能为空，不能晚于今天。
     *
     * <p>未来日期拒绝的理由：算出来必然是 0，落库后就变成"这一天确实零收入"的假记录，
     * 之后真出了单还得记得重算，否则报表永远是 0。
     */
    private void assertBizDate(LocalDate date) {
        if (date == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "请指定业务日期，格式为 yyyy-MM-dd");
        }
        if (date.isAfter(LocalDate.now())) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "业务日期 " + date + " 还没到，未来的账无法对账");
        }
    }

    private static int intOf(Map<String, Object> row, String key) {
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
        return Integer.parseInt(value.toString().trim());
    }

    private static BigDecimal decimalOf(Map<String, Object> row, String key) {
        if (row == null) {
            return BigDecimal.ZERO;
        }
        Object value = row.get(key);
        if (value == null) {
            return BigDecimal.ZERO;
        }
        if (value instanceof BigDecimal) {
            return (BigDecimal) value;
        }
        if (value instanceof Number) {
            return new BigDecimal(value.toString());
        }
        return new BigDecimal(value.toString().trim());
    }
}
