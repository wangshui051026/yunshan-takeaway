package com.yunshan.marketing.vo;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 券试算结果 —— 「这张券在这笔单上能抵多少」的答案。
 *
 * <p><b>为什么抵扣金额可能为 0 而 {@link #usable} 为 false</b>：
 * 不可用不是因为算不出来，而是因为规则不允许（没到门槛、范围不符、已过期）。
 * 两件事分开表达，前端才能分别处理：不可用的券灰掉但仍展示，
 * 让顾客看到「差 3 元可用」这种提示 —— 这是拉高客单价的常规手段，
 * 如果直接把不可用的券藏起来，这个提示位就没了。
 *
 * <p>{@link #reason} 必须是「说清是什么 + 该怎么办」的人话，
 * 例如「还差 12.00 元到满 50 减 10 的门槛，再加一份主食就够」。
 */
@Data
public class CouponCalcResult {

    /** 参与试算的券 id；没券可算时为 null。 */
    private Long couponId;

    /** 券名，便于提示语里直接带出。 */
    private String couponName;

    /** 券面文案，如「满 50 减 10」。 */
    private String faceText;

    /** 这张券能不能用。 */
    private Boolean usable;

    /** 能抵扣多少钱；不可用时为 0.00（不是 null，前端少一层判空）。 */
    private BigDecimal discountAmount;

    /** 抵扣后的应付金额（订单金额 - 抵扣），不可用时等于原订单金额。 */
    private BigDecimal payableAmount;

    /** 不可用原因；可用时为 null。 */
    private String reason;

    /**
     * 整个订单里所有可用券的最大抵扣额（不一定是这张券的）。
     * <p>用它和 {@link #discountAmount} 对比，前端可以显示「有更好的券」。
     */
    private BigDecimal bestDiscountAmount;

    /** 可用券张数（让顾客知道「还有 N 张券能用」）。 */
    private Integer usableCount;
}
