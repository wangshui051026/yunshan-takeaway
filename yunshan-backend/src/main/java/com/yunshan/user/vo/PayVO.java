package com.yunshan.user.vo;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 支付返回。
 */
@Data
@AllArgsConstructor
public class PayVO {

    private Long orderId;
    private String orderNumber;
    private String payNo;
    private String tradeNo;
    private BigDecimal amount;
    private Integer status;
    /** true 表示幂等命中：这单之前已经支付成功。 */
    private boolean reused;
}
