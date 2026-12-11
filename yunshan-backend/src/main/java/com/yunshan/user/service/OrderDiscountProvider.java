package com.yunshan.user.service;

import java.math.BigDecimal;

/**
 * 下单时的优惠计算扩展点（W12）。
 *
 * <p><b>为什么用接口而不是直接依赖 CouponService / PointsService</b>：
 * <ol>
 *   <li><b>避免循环依赖</b>：优惠券模块要读订单来核销，订单模块又要算券，
 *       直接互相注入会形成环。用接口后依赖方向是单向的：订单 → 接口 ← 券模块。</li>
 *   <li><b>可关闭</b>：某个模块没部署（比如只上了订单）时，Spring 注入空列表，
 *       下单流程照常走，只是没有优惠。这比「少一个 Bean 就启动失败」健壮得多。</li>
 *   <li><b>可测试</b>：测试里可以塞一个假实现，不用真跑券和积分的逻辑。</li>
 * </ol>
 *
 * <p><b>调用时序（很重要）</b>：
 * <pre>
 *   1. 订单模块算完明细合计 amount（原价）
 *   2. 调 calculate()：把 amount 交给各扩展点，各自算能抵多少
 *   3. 订单模块按「券先、积分后」的顺序扣减，得到实付
 *   4. 订单落库
 *   5. 事务提交后调 onOrderCreated()：各模块真正核销（锁券、扣积分）
 *   6. 订单退款时调 onOrderRefunded()：各模块回退（退券、退积分）
 * </pre>
 *
 * <p>第 5 步放在事务提交后，是为了避免「券锁了但订单因为别的原因回滚」
 * 这种不一致。代价是极端情况下（提交后进程挂了）可能券没锁，
 * 这比「订单没成但券废了」对用户友好。
 */
public interface OrderDiscountProvider {

    /**
     * 计算这单能抵多少。
     *
     * <p>实现方要做的是**校验 + 计算**，不改任何状态。
     * 真正改状态在 {@link #onOrderCreated}。
     *
     * @param request 计算上下文（用户、原价、券 id、积分、明细）
     * @return 抵扣结果；不能抵扣时返回一个 {@code applicable=false} 的结果并说明原因，
     *         <b>不要抛异常</b>——用户可能只是选了张过期的券，不该整单失败
     */
    DiscountResult calculate(DiscountRequest request);

    /**
     * 订单创建成功（事务已提交）后调用，做真正的核销。
     *
     * <p><b>为什么参数里有 originalAmount 与 appliedAmount 两个金额</b>：
     * 核销时要知道「这一单原本多少、实际抵了多少」，才能正确记账。
     * 只给结果不给原价的话，provider 得回查订单——那时订单可能还没被别的事务提交完。
     *
     * <p>实现方要保证<b>幂等</b>：同一 orderId 重复调用不能重复扣减
     * （靠唯一索引，不要靠「先查有没有」）。
     *
     * @param orderId        新订单 id
     * @param originalAmount 订单明细合计（原价）
     * @param appliedAmount  本 provider 在本单实际抵扣的金额（不适用时为 0，此时直接 return）
     */
    void onOrderCreated(Long orderId, java.math.BigDecimal originalAmount,
                        java.math.BigDecimal appliedAmount);

    /**
     * 订单退款时调用，回退优惠。
     *
     * <p>同样要求幂等：重复退款不能重复退还。
     *
     * @param orderId 订单 id
     */
    void onOrderRefunded(Long orderId);

    /**
     * 本扩展点的优先级，数字小的先算。
     *
     * <p>默认 100。券（10）应该先于积分（20）算：
     * 积分抵扣是按「券后金额」算的，先算券能让用户少花积分。
     */
    default int order() {
        return 100;
    }

    /** 这个扩展点的名字，用于日志与错误信息。 */
    default String providerName() {
        return getClass().getSimpleName();
    }

    // ------------------------------------------------------------------
    // 上下文与结果
    // ------------------------------------------------------------------

    /**
     * 计算上下文。
     *
     * <p>用可变类而不是 Builder：字段就这几个，构造时一次给全，
     * 不需要链式调用那套仪式感。
     */
    class DiscountRequest {
        private final Long userId;
        /** 明细合计（原价），各扩展点都基于这个数算。 */
        private final BigDecimal originalAmount;
        /** 用户想用的券 id，可能为 null。 */
        private final Long couponId;
        /** 用户想用的积分数，可能为 null 或 0。 */
        private final Integer pointsUsed;
        /** 订单涉及的分类 id 列表（用于券的适用范围判断）。 */
        private final java.util.List<Long> categoryIds;
        /** 订单涉及的菜品/套餐 id 列表。 */
        private final java.util.List<Long> dishIds;
        /** 订单涉及的套餐 id 列表。 */
        private final java.util.List<Long> setmealIds;

        public DiscountRequest(Long userId,
                               BigDecimal originalAmount,
                               Long couponId,
                               Integer pointsUsed,
                               java.util.List<Long> categoryIds,
                               java.util.List<Long> dishIds,
                               java.util.List<Long> setmealIds) {
            this.userId = userId;
            this.originalAmount = originalAmount == null ? BigDecimal.ZERO : originalAmount;
            this.couponId = couponId;
            this.pointsUsed = pointsUsed;
            this.categoryIds = categoryIds == null ? java.util.Collections.emptyList() : categoryIds;
            this.dishIds = dishIds == null ? java.util.Collections.emptyList() : dishIds;
            this.setmealIds = setmealIds == null ? java.util.Collections.emptyList() : setmealIds;
        }

        public Long getUserId() {
            return userId;
        }

        public BigDecimal getOriginalAmount() {
            return originalAmount;
        }

        public Long getCouponId() {
            return couponId;
        }

        public Integer getPointsUsed() {
            return pointsUsed;
        }

        public java.util.List<Long> getCategoryIds() {
            return categoryIds;
        }

        public java.util.List<Long> getDishIds() {
            return dishIds;
        }

        public java.util.List<Long> getSetmealIds() {
            return setmealIds;
        }
    }

    /**
     * 抵扣结果。
     *
     * <p>{@code applicable=false} 时 {@code amount} 必须为 0，
     * 且 {@code reason} 要说清为什么不能用（给用户看的话术）。
     */
    class DiscountResult {
        /** 是否可用。 */
        private final boolean applicable;
        /** 抵扣金额（不可用时为 0）。 */
        private final BigDecimal amount;
        /** 抵扣类型，用于订单落库时区分写到哪个列（coupon / points）。 */
        private final String kind;
        /** 不可用的原因，或可用时的说明（如「满50减10」）。 */
        private final String reason;
        /** 实际扣减的积分数（kind=points 时有效）。 */
        private final Integer pointsConsumed;
        /** 使用的券 id（kind=coupon 时有效）。 */
        private final Long couponId;

        private DiscountResult(boolean applicable, BigDecimal amount, String kind,
                               String reason, Integer pointsConsumed, Long couponId) {
            this.applicable = applicable;
            this.amount = amount == null ? BigDecimal.ZERO : amount;
            this.kind = kind;
            this.reason = reason;
            this.pointsConsumed = pointsConsumed;
            this.couponId = couponId;
        }

        public static DiscountResult none(String providerKind, String reason) {
            return new DiscountResult(false, BigDecimal.ZERO, providerKind, reason, null, null);
        }

        public static DiscountResult coupon(BigDecimal amount, Long couponId, String reason) {
            return new DiscountResult(true, amount, "coupon", reason, null, couponId);
        }

        public static DiscountResult points(BigDecimal amount, Integer consumed, String reason) {
            return new DiscountResult(true, amount, "points", reason, consumed, null);
        }

        public boolean isApplicable() {
            return applicable;
        }

        public BigDecimal getAmount() {
            return amount;
        }

        public String getKind() {
            return kind;
        }

        public String getReason() {
            return reason;
        }

        public Integer getPointsConsumed() {
            return pointsConsumed;
        }

        public Long getCouponId() {
            return couponId;
        }
    }
}
