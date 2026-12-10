package com.yunshan.engage.vo;

import lombok.Data;

/**
 * 可预约时段视图：某一天的某一个时段还剩多少名额。
 *
 * <p>为什么要有 {@code available} 这个冗余标记：
 * 前端拿到 {@code remaining=0} 时判断「已满」，但还有另一种不可约的情况——
 * <b>当天且这个时段已经过去了</b>。让前端去比时间会和后端的时区/精度理解不一致
 * （订单模块因时区漂移挂过 CI），所以一律后端算完直接告诉前端能不能约。
 *
 * <p>{@code reason} 只在前端需要解释「为什么不能约」时用；
 * 能约时为 null（Jackson 全局 non_null，不会出现在响应里）。
 */
@Data
public class TimeSlotVO {

    /** 时段字符串，如 {@code 11:00}。回传用这个，不要用下标。 */
    private String time;

    /** 是否已满（占位量达到上限）。 */
    private Boolean full;

    /** 剩余可约数；已过时段或已满时为 0。 */
    private Integer remaining;

    /** 是否可约 = 未过期 且 未满。前端直接用它决定按钮禁用。 */
    private Boolean available;

    /** 不可约的原因（「已过时段」「已约满」）；可约时为 null。 */
    private String reason;
}
