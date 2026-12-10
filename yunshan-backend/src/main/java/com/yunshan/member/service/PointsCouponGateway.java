package com.yunshan.member.service;

import java.math.BigDecimal;

/**
 * 发券出口（积分兑换 → 优惠券模块）的解耦接口。
 *
 * <p><b>为什么要有这层接口，而不是直接注入 {@code CouponService}</b>：
 * 积分模块与优惠券模块是两个人、两个会话并行开发的。如果积分模块直接
 * {@code new CouponService(...)} 或按类名注入，那么优惠券那边还没落地时，
 * <b>整个后端编译不过</b> —— 积分模块的 20 个文件一行都没问题，却因为一个
 * 不属于它的类而全组停摆。
 *
 * <p>接口放在积分模块内部（而不是两侧共用的 common 包）是刻意的：
 * 接口由<b>使用方</b>定义需要什么能力，实现方来适配。反过来（实现方定义接口、
 * 使用方去依赖）会让积分模块反向依赖优惠券模块，编译顺序又绑在一起了。
 *
 * <p>实现约定：
 * <ul>
 *   <li>优惠券模块落地后，由它提供一个 {@code @Component} 实现本接口，
 *       在方法里发一张真实可用的券；</li>
 *   <li>实现方<b>不要</b>在这里扣积分 —— 积分由 {@code PointsRedeemService} 扣，
 *       顺序是「先扣分，成功后再发券」，见那边的注释；</li>
 *   <li>发券失败必须抛异常（不要吞掉返回 null），让积分扣减随事务回滚。</li>
 * </ul>
 */
public interface PointsCouponGateway {

    /**
     * 发一张券给用户。
     *
     * @param userId       收券人
     * @param couponAmount 面额（元）
     * @param threshold    使用门槛（元）；0 表示无门槛
     * @param name         券名模板（如「积分兑换 5 元券」）
     * @param remark       备注（写进券的使用说明）
     * @return 发出去的券 id（供流水与前端展示）；实现方必须返回真实 id
     */
    Long issue(Long userId, BigDecimal couponAmount, BigDecimal threshold, String name, String remark);
}
