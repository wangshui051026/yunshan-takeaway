package com.yunshan.mock;

import com.yunshan.shop.service.ShopConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 模拟支付组件：不连任何真实支付网关（红线：零真实第三方）。
 *
 * <p>失败率读店铺参数 pay.mock.fail.rate，用来演示支付失败分支；
 * 成功时生成可追溯的 payNo / tradeNo，供对账与幂等使用。
 */
@Component
public class MockPayComponent {

    private static final Logger log = LoggerFactory.getLogger(MockPayComponent.class);
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final ShopConfigService shopConfigService;
    private final AtomicLong sequence = new AtomicLong(0);

    @Value("${yunshan.mock.pay-fail-rate:0}")
    private double defaultFailRate;

    public MockPayComponent(ShopConfigService shopConfigService) {
        this.shopConfigService = shopConfigService;
    }

    public MockPayResult pay(String orderNumber, BigDecimal amount, Integer payMethod) {
        String payNo = nextNo("PAY");
        double failRate = resolveFailRate();
        if (failRate > 0 && ThreadLocalRandom.current().nextDouble() < failRate) {
            log.warn("模拟支付失败 order={} amount={} failRate={}", orderNumber, amount, failRate);
            return MockPayResult.fail(payNo, amount, "模拟支付失败，请重试");
        }
        String tradeNo = nextNo("MOCKTRADE");
        log.info("模拟支付成功 order={} amount={} payMethod={} tradeNo={}", orderNumber, amount, payMethod, tradeNo);
        return MockPayResult.ok(payNo, tradeNo, amount);
    }

    private double resolveFailRate() {
        try {
            String configured = shopConfigService.get("pay.mock.fail.rate");
            if (configured != null && !configured.trim().isEmpty()) {
                return Double.parseDouble(configured.trim());
            }
        } catch (Exception e) {
            log.debug("读取支付失败率失败，使用默认值: {}", e.getMessage());
        }
        return defaultFailRate;
    }

    private String nextNo(String prefix) {
        return prefix + LocalDateTime.now().format(TS)
                + String.format("%04d", sequence.incrementAndGet() % 10000);
    }
}
