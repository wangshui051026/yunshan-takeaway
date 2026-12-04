package com.yunshan.shop.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;

/**
 * 经营统计视图：一段时间的营业额 + 趋势 + 菜品排行 + 分类占比。
 */
@Data
public class ShopStatsVO {

    private Summary summary;
    private List<Point> trend;
    private List<DishRank> topDishes;
    private List<Share> categoryShare;

    /**
     * 套餐排行：<b>与 {@link #topDishes} 并列，不混排</b>。
     * 套餐和单品是两种颗粒度，混在一个榜里商家读不出「到底哪样卖得好」。
     */
    private List<SetmealRank> topSetmeals;

    @Data
    public static class Summary {
        /** 今日营业额 */
        private BigDecimal todayAmount;
        /** 今日订单数（已付款口径） */
        private Integer todayOrders;
        /** 今日客单价 */
        private BigDecimal avgTicket;
        /** 当前待接单（提醒商家去处理，不算营业额） */
        private Integer pending;
        /** 累计营业额 */
        private BigDecimal totalAmount;
        /** 累计订单数 */
        private Integer totalOrders;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Point {
        private String date;
        private Integer orderCount;
        private BigDecimal amount;
    }

    @Data
    public static class DishRank {
        private Long dishId;
        private String name;
        private Integer quantity;
        private BigDecimal amount;
    }

    /** 套餐排行条目：形状与菜品排行一致，但 id 是套餐 id。 */
    @Data
    public static class SetmealRank {
        private Long setmealId;
        private String name;
        private Integer quantity;
        private BigDecimal amount;
    }

    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    public static class Share {
        private String name;
        private Integer quantity;
        /** 占比，0-100，保留一位小数 */
        private BigDecimal percent;
    }
}
