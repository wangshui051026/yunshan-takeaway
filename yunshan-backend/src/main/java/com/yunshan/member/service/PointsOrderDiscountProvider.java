package com.yunshan.member.service;

import com.yunshan.common.util.MoneyUtils;
import com.yunshan.member.service.PointsService;
import com.yunshan.user.entity.Order;
import com.yunshan.user.mapper.OrderMapper;
import com.yunshan.user.service.OrderDiscountProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * 积分抵扣在下单流程里的接入点（实现订单模块的 {@link OrderDiscountProvider} 扩展点）。
 *
 * <p><b>为什么本类放在 member 包而不是订单包</b>：订单模块定义了扩展点接口，
 * 各优惠域自己实现自己那一份。依赖方向是单向的（订单 → 接口 ← 积分），
 * 所以积分模块可以独立编译、独立上线；订单模块也不会因为积分模块没部署而起不来
 * （Spring 注入空列表，下单照常走）。
 *
 * <p><b>只做两件事</b>：算（{@link #calculate}，不写库）与核销（{@link #onOrderCreated} /
 * {@link #onOrderRefunded}，写库且幂等）。数量规则全部复用 {@link PointsService}，
 * 本类不自己算汇率与 50% 上限 —— 规则只能有一处实现。
 *
 * <p><b>为什么核销时读订单而不复用 calculate 的入参</b>：订单模块在汇总时会因为
 * 「优惠总额不得超过原价」对积分做等比缩减（见 {@code UserOrderService#capDiscount}），
 * 实际落库的 {@code points_used} 可能小于用户申请的值。以库里的订单行为准，
 * 才能保证「扣的积分 = 订单上写的积分」，否则对账永远差一截。
 */
@Component
public class PointsOrderDiscountProvider implements OrderDiscountProvider {

    private static final Logger log = LoggerFactory.getLogger(PointsOrderDiscountProvider.class);

    private final PointsService pointsService;
    private final OrderMapper orderMapper;

    public PointsOrderDiscountProvider(PointsService pointsService, OrderMapper orderMapper) {
        this.pointsService = pointsService;
        this.orderMapper = orderMapper;
    }

    /** 积分排在券之后（20 > 10）：先让券抵，用户能少花积分。 */
    @Override
    public int order() {
        return 20;
    }

    @Override
    public String providerName() {
        return "points";
    }

    /**
     * 计算本次积分能抵多少。
     *
     * <p>三重校验，任何一条不过都返回 {@code applicable=false} 并说明原因
     * （<b>不抛异常</b>：用户只是填错了积分数，不该让整单失败）：
     * <ol>
     *   <li>申请的积分必须 &gt; 0；</li>
     *   <li>不能超过订单金额的 50%（{@link PointsService#calcMaxUsablePoints} 已合并余额上限）；</li>
     *   <li>账户余额必须够。</li>
     * </ol>
     *
     * <p>超额时不是直接拒绝，而是<b>按上限收敛</b>并返回实际可用值：
     * 用户填 9999 分、上限 320 分时，用 320 分下单比「整单报错让用户重填」体验好得多，
     * 而且省下的分还在账户里。收敛后的值会写进订单的 {@code points_used}，账目自洽。
     */
    @Override
    public DiscountResult calculate(DiscountRequest request) {
        if (request == null || request.getPointsUsed() == null || request.getPointsUsed() <= 0) {
            return DiscountResult.none("points", "未使用积分");
        }
        BigDecimal amount = request.getOriginalAmount();
        if (amount == null || amount.compareTo(MoneyUtils.zero()) <= 0) {
            return DiscountResult.none("points", "订单金额为 0，无法使用积分");
        }

        int requested = request.getPointsUsed();
        int maxUsable = pointsService.calcMaxUsablePoints(request.getUserId(), amount);
        if (maxUsable <= 0) {
            // 余额为 0 或金额太小（不足 1 分钱的可抵额度）
            int balance = pointsService.balanceOf(request.getUserId());
            return DiscountResult.none("points", balance <= 0
                    ? "当前没有可用积分" : "这笔订单金额太小，无法使用积分抵扣");
        }
        int usable = Math.min(requested, maxUsable);
        BigDecimal deduct = pointsService.calcPointsDeduct(usable);
        if (deduct.compareTo(MoneyUtils.zero()) <= 0) {
            return DiscountResult.none("points", "积分不足以抵扣至少 0.01 元");
        }

        String reason = usable < requested
                ? "已使用 " + usable + " 积分抵 " + MoneyUtils.format(deduct) + " 元（本单最多可用 "
                        + maxUsable + " 分）"
                : "已使用 " + usable + " 积分抵 " + MoneyUtils.format(deduct) + " 元";
        return DiscountResult.points(deduct, usable, reason);
    }

    /**
     * 订单创建成功后扣积分。
     *
     * <p>幂等由 {@code uk_points_order_type(order_id, type=2)} 保证：
     * 同一订单重复回调只会插一次流水，第二次撞唯一索引后安静返回。
     *
     * <p>以订单行里的 {@code points_used} 为准（理由见类注释）：
     * 传进来的 {@code appliedAmount} 只用于交叉校验日志，不参与扣分计算。
     */
    @Override
    public void onOrderCreated(Long orderId, BigDecimal originalAmount, BigDecimal appliedAmount) {
        if (orderId == null || appliedAmount == null
                || appliedAmount.compareTo(MoneyUtils.zero()) <= 0) {
            return;
        }
        Order order = orderMapper.selectById(orderId);
        if (order == null) {
            log.warn("积分核销跳过：订单不存在 orderId={}", orderId);
            return;
        }
        Integer used = order.getPointsUsed();
        if (used == null || used <= 0) {
            // 订单上没记积分（可能是优惠被封顶后缩到 0），无需扣
            return;
        }
        int deducted = pointsService.usePoints(order.getUserId(), used, orderId);
        if (deducted > 0) {
            log.info("下单积分抵扣完成 orderId={} userId={} points={} 金额={}",
                    orderId, order.getUserId(), deducted, appliedAmount);
        }
    }

    /**
     * 订单退款时扣回本单获得的积分。
     *
     * <p><b>这里和 {@link PointsRefundHook} 是两条都会走到的退款路径</b>：
     * 订单侧退款会调 {@code refundDiscounts}（逐个 provider），财务侧退款会调
     * {@code FinanceRefundHook}。两边都实现是刻意的双保险 —— 谁被接入都不至于漏掉。
     * 之所以敢这么做，是因为 {@link PointsService#refundPoints} 本身幂等：
     * 它写一条 {@code type=3} 的流水，撞 {@code uk_points_order_type(order_id, type)}
     * 就视为已扣回并返回 0，所以第二条路径只是空跑一次。
     *
     * <p>只扣回「获得的」积分（{@code type=1} 那条流水），
     * 不处理「本单抵扣用掉的积分退回」：后者需要单独的产品口径
     * （是否按比例退、过期是否回收），在需求明确之前不动 ——
     * 静默加一条「退款返还抵扣分」会让对账等式平白多出一个变量。
     */
    @Override
    public void onOrderRefunded(Long orderId) {
        if (orderId == null) {
            return;
        }
        try {
            Order order = orderMapper.selectById(orderId);
            if (order == null) {
                log.warn("积分退款扣回跳过：订单不存在 orderId={}", orderId);
                return;
            }
            int refunded = pointsService.refundPoints(order.getUserId(), orderId);
            if (refunded > 0) {
                log.info("退款扣回积分完成 orderId={} userId={} points={}",
                        orderId, order.getUserId(), refunded);
            }
        } catch (Exception e) {
            // 退款主体已提交，这里失败只记日志，交给人工补偿
            log.error("退款扣回积分失败 orderId={}，需人工核对", orderId, e);
        }
    }
}
