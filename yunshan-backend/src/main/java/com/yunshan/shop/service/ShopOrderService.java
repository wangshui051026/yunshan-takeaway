package com.yunshan.shop.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yunshan.common.constant.OrderStatus;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.common.util.CursorUtils;
import com.yunshan.common.vo.CursorPage;
import com.yunshan.user.entity.Order;
import com.yunshan.user.entity.OrderDetail;
import com.yunshan.user.mapper.OrderDetailMapper;
import com.yunshan.user.mapper.OrderMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 商家侧订单流转：接单 / 拒单 / 派送 / 完成，全部走条件更新。
 */
@Service
public class ShopOrderService {

    private static final Logger log = LoggerFactory.getLogger(ShopOrderService.class);

    private final OrderMapper orderMapper;
    private final OrderDetailMapper orderDetailMapper;

    public ShopOrderService(OrderMapper orderMapper, OrderDetailMapper orderDetailMapper) {
        this.orderMapper = orderMapper;
        this.orderDetailMapper = orderDetailMapper;
    }

    /**
     * 订单列表（游标分页）。
     *
     * <p>与用户端同一套游标逻辑：原来 {@code LIMIT 200} 会让老订单静默消失，
     * 商家找两周前的单会以为系统丢数据。
     *
     * @param statuses 状态集合（可空）——商家「进行中」是 3+4 两个状态
     */
    public CursorPage<Order> list(java.util.Collection<Integer> statuses, String cursor, Integer size) {
        int pageSize = CursorUtils.normalizeSize(size);
        CursorUtils.Cursor c = CursorUtils.decode(cursor);

        LambdaQueryWrapper<Order> query = new LambdaQueryWrapper<>();
        if (statuses != null && !statuses.isEmpty()) {
            query.in(Order::getStatus, statuses);
        }
        if (c != null) {
            query.and(w -> w
                    .lt(Order::getOrderTime, c.asTimestamp())
                    .or(w2 -> w2.eq(Order::getOrderTime, c.asTimestamp()).lt(Order::getId, c.getId())));
        }
        query.orderByDesc(Order::getOrderTime).orderByDesc(Order::getId)
                .last("LIMIT " + (pageSize + 1));

        List<Order> rows = orderMapper.selectList(query);
        boolean hasMore = rows.size() > pageSize;
        if (hasMore) {
            rows = rows.subList(0, pageSize);
        }
        String next = null;
        if (hasMore && !rows.isEmpty()) {
            Order last = rows.get(rows.size() - 1);
            next = CursorUtils.encode(
                    last.getOrderTime().atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),
                    last.getId());
        }
        return new CursorPage<>(rows, next, hasMore);
    }

    public Map<String, Object> detail(Long orderId) {
        Order order = require(orderId);
        List<OrderDetail> details = orderDetailMapper.selectList(
                new LambdaQueryWrapper<OrderDetail>().eq(OrderDetail::getOrderId, orderId));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("order", order);
        result.put("details", details);
        result.put("statusText", OrderStatus.nameOf(order.getStatus()));
        return result;
    }

    /** 2 待接单 → 3 已接单。 */
    public Order accept(Long orderId) {
        transition(orderId, OrderStatus.PENDING_ACCEPT, OrderStatus.ACCEPTED, "接单");
        return require(orderId);
    }

    /** 3 已接单 → 4 派送中。 */
    public Order deliver(Long orderId) {
        transition(orderId, OrderStatus.ACCEPTED, OrderStatus.DELIVERING, "派送");
        return require(orderId);
    }

    /** 4 派送中 → 5 已完成。 */
    public Order complete(Long orderId) {
        transition(orderId, OrderStatus.DELIVERING, OrderStatus.COMPLETED, "完成");
        return require(orderId);
    }

    /** 2 待接单 → 7 已退款（商家拒单，模拟退款不真实扣款）。 */
    /**
     * 商家主动退款：2 待接单 / 3 已接单 / 4 派送中 → 7 已退款。
     *
     * <p>和「拒单」是同一个业务结果（钱退回去、单终止），区别只在起点状态。
     * 分开两套接口会让前端要在「拒单/退款」之间做判断，这里合成一个动作。
     */
    public Order refund(Long orderId, String reason) {
        Order order = require(orderId);
        String finalReason = (reason == null || reason.trim().isEmpty()) ? "商家退款" : reason.trim();
        int rows = order.getStatus() == OrderStatus.PENDING_ACCEPT
                ? orderMapper.rejectAndRefund(orderId, finalReason)
                : orderMapper.refundInProgress(orderId, finalReason);
        if (rows != 1) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "退款失败：订单当前为「" + OrderStatus.nameOf(require(orderId).getStatus())
                            + "」，只有待接单 / 已接单 / 派送中可退款");
        }
        log.info("商家退款 orderId={} 原状态={} reason={}", orderId, order.getStatus(), finalReason);
        return require(orderId);
    }

    public Order reject(Long orderId, String reason) {
        Order order = require(orderId);
        String finalReason = (reason == null || reason.trim().isEmpty()) ? "商家拒单" : reason.trim();
        int rows = orderMapper.rejectAndRefund(orderId, finalReason);
        if (rows != 1) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "拒单失败：订单当前为「" + OrderStatus.nameOf(require(orderId).getStatus()) + "」，不能拒单");
        }
        log.info("商家拒单 orderId={} 原状态={} reason={}", orderId, order.getStatus(), finalReason);
        return require(orderId);
    }

    private void transition(Long orderId, int expected, int target, String action) {
        require(orderId);
        int rows;
        if (expected == OrderStatus.PENDING_ACCEPT && target == OrderStatus.ACCEPTED) {
            rows = orderMapper.accept(orderId);
        } else if (expected == OrderStatus.ACCEPTED && target == OrderStatus.DELIVERING) {
            rows = orderMapper.deliver(orderId);
        } else if (expected == OrderStatus.DELIVERING && target == OrderStatus.COMPLETED) {
            rows = orderMapper.complete(orderId);
        } else {
            throw new IllegalArgumentException("未定义的状态流转：" + expected + "→" + target);
        }

        if (rows != 1) {
            Order current = require(orderId);
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    action + "失败：订单当前为「" + OrderStatus.nameOf(current.getStatus())
                            + "」，期望「" + OrderStatus.nameOf(expected) + "」");
        }
        log.info("订单{}成功 orderId={} {}→{}", action, orderId, expected, target);
    }

    private Order require(Long orderId) {
        Order order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "订单不存在");
        }
        return order;
    }
}
