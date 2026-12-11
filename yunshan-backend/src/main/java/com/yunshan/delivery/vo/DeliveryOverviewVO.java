package com.yunshan.delivery.vo;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 配送总览：商家/后台打开配送页第一眼看到的 6 个数字。
 *
 * <p><b>为什么这 6 个</b>：它们回答的是三个问题，多一个都是噪音。
 * <ul>
 *   <li>运力够不够 → {@code riderTotal} / {@code riderOnline} / {@code riderIdle}</li>
 *   <li>有没有单卡住 → {@code pendingCount} / {@code oldestPendingMinutes}</li>
 *   <li>送得好不好 → {@code todayDone} / {@code avgMinutes} / {@code avgDistanceKm}</li>
 * </ul>
 *
 * <p><b>{@code avgMinutes} 的口径在注释里写死</b>：所有已送达任务的
 * (arrive_time − assign_time) 平均值，单位分钟。故意用「派单→送达」而不是
 * 「下单→送达」：前者是骑手的表现，后者还包含商家做饭的时间，
 * 拿来考核骑手是不公平的，拿来做运营又太笼统。口径只能有一个，写在这里，别再算第二套。
 *
 * <p>所有数值型字段都不为 null（没有数据时给 0 / 0.00），
 * 前端可以直接 {@code toFixed(1)} 而不用先判空 —— 总览页因为一个 null
 * 显示成 "NaN" 或空白，是最容易漏测的低级缺陷。
 */
@Data
public class DeliveryOverviewVO {

    /** 骑手总数（不含已删除）。 */
    private Integer riderTotal;

    /** 在线骑手数（空闲 + 配送中）。 */
    private Integer riderOnline;

    /** 空闲骑手数（在线且在手单数 < 5），即「现在还能接单的人」。 */
    private Integer riderIdle;

    /** 待派单数量。 */
    private Integer pendingCount;

    /** 最久的待派单已经等了多久（分钟）；没有待派单时为 0。 */
    private Long oldestPendingMinutes;

    /** 今日完成单数。 */
    private Integer todayDone;

    /**
     * 平均配送时长（分钟）= AVG(arrive_time − assign_time)，保留 1 位小数。
     * 没有任何已送达任务时为 0.0。
     */
    private BigDecimal avgMinutes;

    /** 平均配送距离（km），保留 2 位小数；无数据时为 0.00。 */
    private BigDecimal avgDistanceKm;
}
