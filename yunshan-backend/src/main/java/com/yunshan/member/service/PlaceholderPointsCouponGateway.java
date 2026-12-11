package com.yunshan.member.service;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * {@link PointsCouponGateway} 的占位实现：让积分模块可以<b>独立编译与启动</b>。
 *
 * <p><b>为什么需要一个会抛异常的实现，而不是干脆不写实现类</b>：
 * Spring 注入 {@code PointsCouponGateway} 时如果容器里一个实现都没有，
 * 应用启动直接失败（{@code NoSuchBeanDefinitionException}），
 * 结果是「积分模块能编译但整个后端起不来」，比编译不过更难排查。
 * 放一个显式的占位实现，启动是好的，只有<b>真正去兑换时</b>才报一条人能看懂的错误。
 *
 * <p><b>为什么消息里要写「优惠券模块还没接入」</b>：看到 {@code UnsupportedOperationException}
 * 的堆栈没人知道是谁的问题。消息里说清「功能还没上线」，前端就能把这句话直接展示给用户，
 * 而不是弹「服务器内部错误」；再补一句「积分没有被扣掉」，用户才不会反复重试。
 *
 * <p><b>怎么被替换掉</b>：{@code PointsRedeemService} 通过 {@code ObjectProvider}
 * 收集所有实现，并<b>优先使用非占位实现</b>。所以优惠券模块只要新增自己的
 * {@code @Component implements PointsCouponGateway}，兑换立刻生效，
 * 不需要改积分模块一行代码，也不需要删本类（留着它作为兜底更安全）。
 *
 * <p><b>TODO（优惠券模块负责实现）</b>：
 * <ol>
 *   <li>按面额找/建一个 {@code coupon_template}（满减或无门槛类型，量不限）；</li>
 *   <li>调 {@code CouponService#issue(userId, templateId)} 真发一张券；</li>
 *   <li>把新券 id 返回给本接口的调用方。</li>
 * </ol>
 * 本类不实现这些，是因为它属于优惠券域的规则（模板校验、限领、快照），
 * 放在积分模块里会造成两套券规则。
 */
@Component
public class PlaceholderPointsCouponGateway implements PointsCouponGateway {

    /** 框架判定「这只是占位」用的标记：有真实实现时会在选择逻辑里让位。 */
    public boolean isPlaceholder() {
        return true;
    }

    /**
     * 占位实现：直接抛 {@link UnsupportedOperationException}。
     *
     * <p>抛出点选在这里（而不是返回 null）是刻意的：返回 null 会让调用方以为
     * 「券 id 就是空的」从而把兑换当成成功，用户的分被扣了却没券。
     * 抛异常则必然让事务回滚，积分退回。
     *
     * <p>异常文案用英文类名的原味消息由 {@code PointsRedeemService} 捕获后
     * 换成给用户看的中文提示，所以这里只说清「谁没实现」。
     */
    @Override
    public Long issue(Long userId, BigDecimal couponAmount, BigDecimal threshold,
                      String name, String remark) {
        throw new UnsupportedOperationException(
                "PointsCouponGateway 尚无真实实现：待优惠券模块提供 issue(userId, templateId) 适配");
    }
}
