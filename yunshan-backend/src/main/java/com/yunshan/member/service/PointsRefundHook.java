package com.yunshan.member.service;

import com.yunshan.finance.service.FinanceRefundHook;
import com.yunshan.user.entity.Order;
import com.yunshan.user.mapper.OrderMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 退款联动：订单退款成功后把本单发放的积分扣回来。
 *
 * <p><b>为什么实现财务模块的 {@link FinanceRefundHook} 而不是改退款流程</b>：
 * 财务模块只负责「钱退回去」，券和积分这些周边资源由各域自己归还 —— 那是它
 * 明确写下的契约。本类就是一个实现方，好处是：
 * <ol>
 *   <li>积分模块不需要被退款代码 import，两边可以独立编译上线；</li>
 *   <li>没有实现时财务模块注入空列表照样跑（积分模块没部署也不会拖垮退款）；</li>
 *   <li>退款主流程已经提交，本类失败只记日志、不抛业务异常 —— 否则
 *       「积分扣回失败」会把已经退成功的钱再回滚掉。</li>
 * </ol>
 *
 * <p><b>幂等</b>：{@link PointsService#refundPoints} 内部写一条 {@code type=3} 的流水，
 * 撞 {@code uk_points_order_type(order_id, type)} 就视为已扣回。
 * 补偿重试、人工修数据重复触发都不会多扣一次。
 *
 * <p><b>扣不动的处理</b>：用户可能已经把分花掉了。这里按「有多少扣多少」执行
 * （Service 内部已保证不扣成负数），差额系统兜底 —— 这是行业通行做法，
 * 也好过让余额变负、把异常态传染给后续所有积分操作。
 */
@Component
public class PointsRefundHook implements FinanceRefundHook {

    private static final Logger log = LoggerFactory.getLogger(PointsRefundHook.class);

    private final PointsService pointsService;
    private final OrderMapper orderMapper;

    public PointsRefundHook(PointsService pointsService, OrderMapper orderMapper) {
        this.pointsService = pointsService;
        this.orderMapper = orderMapper;
    }

    @Override
    public void onRefund(Long orderId) {
        if (orderId == null) {
            return;
        }
        try {
            Order order = orderMapper.selectById(orderId);
            if (order == null) {
                log.warn("退款积分扣回跳过：订单不存在 orderId={}", orderId);
                return;
            }
            int refunded = pointsService.refundPoints(order.getUserId(), orderId);
            if (refunded > 0) {
                log.info("退款扣回积分 orderId={} userId={} points={}",
                        orderId, order.getUserId(), refunded);
            } else {
                log.debug("退款无需扣回积分（本单未发放过）orderId={}", orderId);
            }
        } catch (Exception e) {
            // 按钩子契约：不向外抛，避免把已成功的退款整笔回滚；留 orderId 供人工补偿
            log.error("退款扣回积分失败，需人工核对 orderId={}", orderId, e);
        }
    }
}
