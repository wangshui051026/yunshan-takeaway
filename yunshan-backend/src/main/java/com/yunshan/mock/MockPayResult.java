package com.yunshan.mock;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 模拟支付结果。
 */
@Data
@AllArgsConstructor
public class MockPayResult {

    private boolean success;
    private String payNo;
    private String tradeNo;
    private BigDecimal amount;
    private String message;

    public static MockPayResult ok(String payNo, String tradeNo, BigDecimal amount) {
        return new MockPayResult(true, payNo, tradeNo, amount, "模拟支付成功");
    }

    public static MockPayResult fail(String payNo, BigDecimal amount, String message) {
        return new MockPayResult(false, payNo, null, amount, message);
    }
}
