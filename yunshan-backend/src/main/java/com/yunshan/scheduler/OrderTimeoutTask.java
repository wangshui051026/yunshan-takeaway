package com.yunshan.scheduler;

import com.yunshan.user.service.UserOrderService;
import com.yunshan.shop.service.ShopConfigService;
import com.yunshan.user.mapper.OrderMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * BR-01 待付款超时取消：每 60 秒扫一次，逐单条件更新，单笔失败不影响其余。
 */
@Component
public class OrderTimeoutTask {

    private static final Logger log = LoggerFactory.getLogger(OrderTimeoutTask.class);

    private final OrderMapper orderMapper;
    private final ShopConfigService shopConfigService;
    private final UserOrderService userOrderService;

    public OrderTimeoutTask(OrderMapper orderMapper, ShopConfigService shopConfigService,
                            UserOrderService userOrderService) {
        this.orderMapper = orderMapper;
        this.shopConfigService = shopConfigService;
        this.userOrderService = userOrderService;
    }

    @Scheduled(fixedDelayString = "${yunshan.order.timeout-scan-ms:60000}")
    public void scan() {
        int minutes = shopConfigService.getInt("order.timeout.minutes", 15);
        List<Long> ids = orderMapper.selectTimeoutUnpaidIds(minutes);
        if (ids.isEmpty()) {
            return;
        }
        int cancelled = 0;
        for (Long id : ids) {
            try {
                if (orderMapper.cancelUnpaid(id, "超时 " + minutes + " 分钟未支付，系统自动取消") == 1) {
                    // 超时取消后把库存还回去（W14）。放在 CAS 之后，
                    // 只有真正取消了才还，重复扫描不会重复还。
                    // 单独 try-catch：还库存失败不该影响计数与后续订单处理。
                    try {
                        userOrderService.releaseStock(id);
                    } catch (Exception e) {
                        log.error("超时取消后释放库存失败 orderId={}", id, e);
                    }
                    cancelled++;
                }
            } catch (Exception e) {
                log.error("超时取消失败 orderId={}", id, e);
            }
        }
        log.info("超时扫描完成 候选={} 实际取消={} 阈值={}分钟", ids.size(), cancelled, minutes);
    }
}
