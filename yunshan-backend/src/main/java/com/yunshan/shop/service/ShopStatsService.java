package com.yunshan.shop.service;

import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.shop.mapper.ShopStatsMapper;
import com.yunshan.shop.vo.ShopStatsVO;
import com.yunshan.common.util.MoneyUtils;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 经营统计（W3）：今日概况 + 近 N 天趋势 + 菜品排行 + 分类占比。
 *
 * <p>两个刻意的处理：
 * <ul>
 *   <li><b>趋势补零</b>：没有订单的那天也要出现，否则柱子会被拉宽，
 *       商家会误以为「那天卖得比实际多」；</li>
 *   <li><b>不做缓存</b>：这里是商家主动点开才看的页面，不是 30 秒轮询的看板，
 *       加缓存反而让商家改完单看到旧数字。</li>
 * </ul>
 */
@Service
public class ShopStatsService {

    private static final int MIN_DAYS = 7;
    private static final int MAX_DAYS = 90;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private final ShopStatsMapper shopStatsMapper;

    public ShopStatsService(ShopStatsMapper shopStatsMapper) {
        this.shopStatsMapper = shopStatsMapper;
    }

    public ShopStatsVO overview(Integer days) {
        int span = days == null ? MIN_DAYS : Math.max(MIN_DAYS, Math.min(MAX_DAYS, days));

        ShopStatsVO vo = new ShopStatsVO();
        vo.setSummary(buildSummary());
        vo.setTrend(buildTrend(span));
        vo.setTopDishes(buildTopDishes());
        vo.setTopSetmeals(buildTopSetmeals());
        vo.setCategoryShare(buildShare());
        return vo;
    }

    private ShopStatsVO.Summary buildSummary() {
        ShopStatsVO.Summary summary = new ShopStatsVO.Summary();
        Map<String, Object> today = shopStatsMapper.today();
        Map<String, Object> total = shopStatsMapper.total();

        summary.setTodayOrders(intOf(today, "orderCount"));
        summary.setTodayAmount(moneyOf(today, "amount"));
        summary.setAvgTicket(moneyOf(today, "avgTicket"));
        summary.setTotalOrders(intOf(total, "orderCount"));
        summary.setTotalAmount(moneyOf(total, "amount"));
        Integer pending = shopStatsMapper.pendingCount();
        summary.setPending(pending == null ? 0 : pending);
        return summary;
    }

    /** 从 今天-span+1 到今天，逐天补齐；数据库没有的日期补 0。 */
    private List<ShopStatsVO.Point> buildTrend(int span) {
        Map<String, Map<String, Object>> byDay = new LinkedHashMap<>();
        for (Map<String, Object> row : shopStatsMapper.dailyTrend(span - 1)) {
            byDay.put(String.valueOf(row.get("day")), row);
        }
        List<ShopStatsVO.Point> points = new ArrayList<>(span);
        LocalDate today = LocalDate.now();
        for (int i = span - 1; i >= 0; i--) {
            LocalDate day = today.minusDays(i);
            String key = day.format(DAY);
            Map<String, Object> row = byDay.get(key);
            points.add(new ShopStatsVO.Point(
                    key,
                    row == null ? 0 : intOf(row, "orderCount"),
                    row == null ? MoneyUtils.zero() : moneyOf(row, "amount")));
        }
        return points;
    }

    private List<ShopStatsVO.DishRank> buildTopDishes() {
        List<ShopStatsVO.DishRank> ranks = new ArrayList<>();
        for (Map<String, Object> row : shopStatsMapper.topDishes(5)) {
            ShopStatsVO.DishRank rank = new ShopStatsVO.DishRank();
            rank.setDishId(longOf(row, "dishId"));
            rank.setName(row.get("name") == null ? "已删除菜品" : String.valueOf(row.get("name")));
            rank.setQuantity(intOf(row, "quantity"));
            rank.setAmount(moneyOf(row, "amount"));
            ranks.add(rank);
        }
        return ranks;
    }

    /**
     * 套餐排行。
     * <p>与菜品榜并列存在而不是合并：一次套餐单只有一行 "order_detail"（name=套餐名），
     * 混进菜品榜就会和单品抢名次，而它们的「份」根本不是同一个东西。
     */
    private List<ShopStatsVO.SetmealRank> buildTopSetmeals() {
        List<ShopStatsVO.SetmealRank> ranks = new ArrayList<>();
        for (Map<String, Object> row : shopStatsMapper.setmealTop(5)) {
            ShopStatsVO.SetmealRank rank = new ShopStatsVO.SetmealRank();
            rank.setSetmealId(longOf(row, "setmealId"));
            rank.setName(row.get("name") == null ? "已删除套餐" : String.valueOf(row.get("name")));
            rank.setQuantity(intOf(row, "quantity"));
            rank.setAmount(moneyOf(row, "amount"));
            ranks.add(rank);
        }
        return ranks;
    }

    private List<ShopStatsVO.Share> buildShare() {
        List<Map<String, Object>> rows = shopStatsMapper.categoryShare();
        int sum = 0;
        for (Map<String, Object> row : rows) {
            sum += intOf(row, "quantity");
        }
        List<ShopStatsVO.Share> shares = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            int quantity = intOf(row, "quantity");
            BigDecimal percent = sum == 0 ? MoneyUtils.zero()
                    : BigDecimal.valueOf(quantity * 100.0 / sum).setScale(1, RoundingMode.HALF_UP);
            shares.add(new ShopStatsVO.Share(String.valueOf(row.get("name")), quantity, percent));
        }
        return shares;
    }

    private int intOf(Map<String, Object> row, String key) {
        Object value = row == null ? null : row.get(key);
        return value instanceof Number ? ((Number) value).intValue() : 0;
    }

    private long longOf(Map<String, Object> row, String key) {
        Object value = row == null ? null : row.get(key);
        return value instanceof Number ? ((Number) value).longValue() : 0L;
    }

    private BigDecimal moneyOf(Map<String, Object> row, String key) {
        Object value = row == null ? null : row.get(key);
        if (value instanceof BigDecimal) {
            return (BigDecimal) value;
        }
        return value instanceof Number
                ? BigDecimal.valueOf(((Number) value).doubleValue()).setScale(2, RoundingMode.HALF_UP)
                : MoneyUtils.zero();
    }
}
