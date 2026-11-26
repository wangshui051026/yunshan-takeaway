package com.yunshan.admin.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * 后台总览（只读聚合，供 W1 登录壳展示"系统确实在跑"）。
 *
 * <p>全部指标来自既有 16 张表，不新增表、不写业务逻辑，W4 再扩展成正式报表。
 */
@Data
public class AdminOverviewVO {

    private Summary summary;
    private List<StatusSlice> statuses;
    private List<TrendPoint> trend;
    private List<TopDish> topDishes;

    /** 顶部四联卡。 */
    @Data
    public static class Summary {
        /** 今日订单数 */
        private long todayOrders;
        /** 今日成交额（已支付及之后的状态） */
        private BigDecimal todayPaidAmount;
        /** 待接单（需要商家处理） */
        private long waitingAccept;
        /** 今日新增顾客 */
        private long todayNewUsers;
        /** 累计订单数 */
        private long totalOrders;
        /** 累计成交额 */
        private BigDecimal totalPaidAmount;
    }

    /** 7 态分布。 */
    @Data
    public static class StatusSlice {
        private int status;
        private String statusText;
        private long count;
    }

    /** 近 7 日趋势。 */
    @Data
    public static class TrendPoint {
        /** yyyy-MM-dd */
        private String date;
        private long orderCount;
        private BigDecimal paidAmount;
    }

    /** 热销菜品 Top N。 */
    @Data
    public static class TopDish {
        private String name;
        private long quantity;
        private BigDecimal amount;
    }
}
