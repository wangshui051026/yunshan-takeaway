package com.yunshan.user.service;

import java.math.BigDecimal;

/**
 * 一次下单里所有优惠的汇总结果（W12）。
 *
 * <p>订单落库时这几个数各写各的列，不合并：
 * 对账要能分别看到「券让了多少」「积分抵了多少」，
 * 合成一个「总优惠」就拆不出来了。
 */
public class DiscountApplyResult {

    /** 券抵扣金额。 */
    private BigDecimal couponAmount = BigDecimal.ZERO;

    /** 使用的券 id。 */
    private Long couponId;

    /** 积分抵扣金额。 */
    private BigDecimal pointsDeduct = BigDecimal.ZERO;

    /** 使用的积分数。 */
    private Integer pointsUsed = 0;

    /**
     * 给用户的说明（如「已用满50减10券，省 10.00」）。
     * 多个优惠时用「；」连接。
     */
    private String summary = "";

    public static DiscountApplyResult empty() {
        return new DiscountApplyResult();
    }

    public void addCoupon(BigDecimal amount, Long id, String reason) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        this.couponAmount = this.couponAmount.add(amount);
        this.couponId = id;
        appendSummary(reason);
    }

    public void addPoints(BigDecimal amount, Integer points, String reason) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        this.pointsDeduct = this.pointsDeduct.add(amount);
        this.pointsUsed = (this.pointsUsed == null ? 0 : this.pointsUsed)
                + (points == null ? 0 : points);
        appendSummary(reason);
    }

    private void appendSummary(String reason) {
        if (reason == null || reason.isEmpty()) {
            return;
        }
        if (summary == null || summary.isEmpty()) {
            summary = reason;
        } else {
            summary = summary + "；" + reason;
        }
    }

    /** 总优惠金额。 */
    public BigDecimal totalDiscount() {
        return couponAmount.add(pointsDeduct);
    }

    public BigDecimal getCouponAmount() {
        return couponAmount;
    }

    public Long getCouponId() {
        return couponId;
    }

    public BigDecimal getPointsDeduct() {
        return pointsDeduct;
    }

    public Integer getPointsUsed() {
        return pointsUsed;
    }

    public String getSummary() {
        return summary;
    }
}
