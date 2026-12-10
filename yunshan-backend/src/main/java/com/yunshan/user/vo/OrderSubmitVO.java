package com.yunshan.user.vo;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 下单返回：订单号 + 后端重算的实付金额 + 当前状态。
 *
 * <p><b>amount 的语义（W12 起）</b>：这里返回的是<b>实付金额</b>
 * （原价 - 券抵扣 - 积分抵扣），不是明细合计。
 * 前端拿它去跳转支付页，必须是用户真正要付的钱。
 *
 * <p>原价与各项优惠单独返回，前端要在结算页展示「原价 / 券 / 积分 / 实付」四行，
 * 只给一个合计会让人怀疑「怎么便宜了、便宜在哪」。
 */
@Data
@AllArgsConstructor
public class OrderSubmitVO {

    private Long orderId;
    private String number;

    /** 实付金额 = 原价 - 券 - 积分。 */
    private BigDecimal amount;

    private Integer status;

    /** true 表示命中幂等键，返回的是之前那笔订单。 */
    private boolean reused;

    /** 明细合计（原价）。 */
    private BigDecimal originalAmount;

    /** 券抵扣。 */
    private BigDecimal couponAmount;

    /** 积分抵扣。 */
    private BigDecimal pointsDeduct;

    /** 使用的积分数。 */
    private Integer pointsUsed;

    /** 优惠说明，如「满50减10；积分抵 2.00」。 */
    private String discountSummary;

    /**
     * 向后兼容的构造：只给实付金额时，原价视为等于实付、无优惠。
     *
     * <p>保留它是因为幂等命中的分支不需要重新算优惠（订单里已经有了），
     * 让它传四个参数会逼着那一处回查一遍，没必要。
     */
    public OrderSubmitVO(Long orderId, String number, BigDecimal amount,
                         Integer status, boolean reused) {
        this(orderId, number, amount, status, reused, amount, null, null, null, null);
    }

    /** 带优惠明细的完整构造。 */
    public static OrderSubmitVO withDiscount(Long orderId, String number,
                                             BigDecimal originalAmount,
                                             BigDecimal couponAmount,
                                             BigDecimal pointsDeduct,
                                             Integer pointsUsed,
                                             String discountSummary,
                                             Integer status,
                                             boolean reused) {
        BigDecimal payable = originalAmount == null ? BigDecimal.ZERO : originalAmount;
        if (couponAmount != null) {
            payable = payable.subtract(couponAmount);
        }
        if (pointsDeduct != null) {
            payable = payable.subtract(pointsDeduct);
        }
        if (payable.compareTo(BigDecimal.ZERO) < 0) {
            payable = BigDecimal.ZERO;
        }
        return new OrderSubmitVO(orderId, number, payable, status, reused,
                originalAmount, couponAmount, pointsDeduct, pointsUsed, discountSummary);
    }
}
