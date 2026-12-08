package com.yunshan.scheduler;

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

    public OrderTimeoutTask(OrderMapper orderMapper, ShopConfigService shopConfigService) {
        this.orderMapper = orderMapper;
        this.shopConfigService = shopConfigService;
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
                    cancelled++;
                }
            } catch (Exception e) {
                log.error("超时取消失败 orderId={}", id, e);
            }
        }
        log.info("超时扫描完成 候选={} 实际取消={} 阈值={}分钟", ids.size(), cancelled, minutes);
    }
}
