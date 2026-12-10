package com.yunshan.user.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 订单主表。状态见 {@link com.yunshan.common.constant.OrderStatus}。
 *
 * <p><b>金额字段的关系（W12 接入优惠券与积分后）</b>：
 * <pre>
 *   amount        = 菜品/套餐明细合计（原价，不含任何优惠）
 *   couponAmount  = 优惠券抵扣
 *   pointsDeduct  = 积分抵扣
 *   实付          = amount - couponAmount - pointsDeduct
 * </pre>
 *
 * <p>为什么不直接存一个 payable 字段：对账时要能分别看到「券让了多少」
 * 「积分抵了多少」，合成一个数就拆不出来了。实付金额由上面三个字段算出来，
 * 不需要冗余存储——冗余就会有「三个数加起来对不上」的风险。
 */
@Data
@TableName("orders")
public class Order {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String number;
    private Integer status;
    private Long userId;
    private Long addressBookId;
    private String consignee;
    private String phone;
    private String address;

    /** 明细合计（原价）。 */
    private BigDecimal amount;

    /** 使用的优惠券 id；没用券为 null。 */
    private Long couponId;

    /** 优惠券抵扣金额。 */
    private BigDecimal couponAmount;

    /** 使用积分数；没用积分为 0。 */
    private Integer pointsUsed;

    /** 积分抵扣金额。 */
    private BigDecimal pointsDeduct;

    /** 本单获得积分（支付后发放）。 */
    private Integer pointsEarned;

    /** 1 到店自取 2 配送。 */
    private Integer pickupType;

    /** 预约取餐时间（如 12:30）；立即单为 null。 */
    private String reserveTime;

    private String remark;
    private Integer payMethod;
    private LocalDateTime orderTime;
    private LocalDateTime checkoutTime;
    private LocalDateTime cancelTime;
    private String cancelReason;
    private LocalDateTime deliveryTime;
    private LocalDateTime completeTime;
    private String idempotencyKey;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    /**
     * 实付金额 = 明细合计 - 券抵扣 - 积分抵扣。
     *
     * <p>不落库，用计算属性。用户积分和券都不足以抵扣到负数，
     * 但这里还是做了兜底：算出来小于 0 时返回 0。
     */
    public BigDecimal payableAmount() {
        BigDecimal payable = amount == null ? BigDecimal.ZERO : amount;
        if (couponAmount != null) {
            payable = payable.subtract(couponAmount);
        }
        if (pointsDeduct != null) {
            payable = payable.subtract(pointsDeduct);
        }
        return payable.compareTo(BigDecimal.ZERO) < 0 ? BigDecimal.ZERO : payable;
    }
}
