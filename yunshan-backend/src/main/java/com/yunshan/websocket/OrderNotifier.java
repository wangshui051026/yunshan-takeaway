package com.yunshan.websocket;

import com.yunshan.user.entity.Order;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 订单事件 → 商家端推送。
 *
 * <p>单独一层的意义：业务代码只依赖这个接口，换成本地 WS / Redis 广播 / 消息队列都不用改业务；
 * 同时把"推送失败"限制在这一层，绝不让它是支付链路的失败原因。
 */
@Component
public class OrderNotifier {

    private static final Logger log = LoggerFactory.getLogger(OrderNotifier.class);

    private final ShopNotifyHandler shopNotifyHandler;

    public OrderNotifier(ShopNotifyHandler shopNotifyHandler) {
        this.shopNotifyHandler = shopNotifyHandler;
    }

    /** 支付成功（2 待接单）后推送：商家真正要处理的单从这里开始。 */
    public void newOrder(Order order) {
        if (order == null) {
            return;
        }
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("type", "new-order");
            payload.put("orderId", order.getId());
            payload.put("number", order.getNumber());
            payload.put("amount", order.getAmount());
            payload.put("consignee", order.getConsignee());
            payload.put("address", order.getAddress());
            payload.put("remark", order.getRemark());
            payload.put("status", order.getStatus());
            payload.put("orderTime", order.getOrderTime() == null ? null : order.getOrderTime().toString());
            payload.put("online", shopNotifyHandler.onlineCount());
            shopNotifyHandler.broadcast(payload);
            log.info("来单推送 orderId={} number={}", order.getId(), order.getNumber());
        } catch (Exception e) {
            // 推送是增强项，挂了也不能影响支付结果
            log.warn("来单推送失败 orderId={} err={}", order.getId(), e.getMessage());
        }
    }
}
