package com.yunshan.delivery.vo;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 骑手展示视图（商家端花名册 / 后台监管）。
 *
 * <p><b>为什么带上 {@code statusText} 而不是让前端自己映射</b>：
 * 三端都会显示这个状态，映射散在三个前端里就会出现
 * 「商家端叫配送中、后台叫忙碌、小程序叫送餐中」的三种口径。
 * 文案在 {@link com.yunshan.delivery.entity.Rider#nameOf} 里定义一次。
 *
 * <p>{@code todayDone} 单独查一次而不是用 total_orders：累计完成数是终身值，
 * 排班和绩效看的是今天。两个数都在，前端才能同时显示「今日 8 单 / 累计 326 单」。
 *
 * <p>{@code onTimeRate} 不放进来：现在没有「超时判定」的业务口径
 * （承诺时长写在哪、以谁的时间为准都没定），先算一个数字出来等于编数据。
 * 等口径定了再加，比现在加一个拍脑袋的字段更负责。
 */
@Data
public class RiderVO {

    private Long id;
    private String name;
    private String phone;

    /** 1 空闲 2 配送中 3 离线。 */
    private Integer status;

    /** 状态文案（空闲 / 配送中 / 离线），后端给唯一口径。 */
    private String statusText;

    /** 是否在线（1/2 为在线）。前端据此决定头像亮灰，不用自己再判断一次。 */
    private Boolean online;

    /** 当前在手单数。 */
    private Integer currentOrders;

    /** 还能接几单 = 上限 5 − 在手数；已满则为 0，不会是负数。 */
    private Integer remainingCapacity;

    /** 是否还能接单（在线 且 未满 5 单）—— 派单下拉框据此禁用。 */
    private Boolean assignable;

    /** 累计完成单数。 */
    private Integer totalOrders;

    /** 今日完成单数。 */
    private Integer todayDone;

    /** 评分 0–5。 */
    private BigDecimal rating;
}
