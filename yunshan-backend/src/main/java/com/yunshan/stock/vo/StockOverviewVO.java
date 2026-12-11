package com.yunshan.stock.vo;

import lombok.Data;

import java.time.LocalDate;

/**
 * 库存总览：商家端顶部那排数字卡片。
 *
 * <p>四个数回答四个不同的问题，所以不能合并：
 * <ul>
 *   <li>{@code onSaleCount}「现在还能卖几道」——决定顾客能点多少；</li>
 *   <li>{@code soldoutCount}「今天关了几道」——沽清太多说明备货不足；</li>
 *   <li>{@code lowStockCount}「哪几道快没了」——催商家补货的那一个；</li>
 *   <li>{@code totalSold}「今天卖了多少份」——经营结果。</li>
 * </ul>
 *
 * <p>口径提示：{@code onSaleCount + soldoutCount} 等于当日<b>有库存记录</b>的在售菜品数，
 * 不含还没设置过库存的菜。没设置过的菜默认按「不限量」卖，它们是能卖的，
 * 只是不在这两个数里——这条取舍写在 service 的注释里，前端展示时配一句说明即可。
 */
@Data
public class StockOverviewVO {

    private LocalDate stockDate;

    /** 在售菜品数（未沽清且没卖完）。 */
    private Integer onSaleCount;

    /** 已沽清数（手工沽清 + 卖完，都算「今天点不了」）。 */
    private Integer soldoutCount;

    /** 低库存预警数（剩余少于阈值）。 */
    private Integer lowStockCount;

    /** 今日总销量（份）。 */
    private Integer totalSold;

    /** 本次统计用的低库存阈值，跟着数字一起返回，前端不用再猜阈值是多少。 */
    private Integer lowStockThreshold;
}
