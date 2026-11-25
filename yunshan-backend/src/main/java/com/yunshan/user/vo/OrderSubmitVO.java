package com.yunshan.user.vo;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 下单返回：订单号 + 后端重算金额 + 当前状态。
 */
@Data
@AllArgsConstructor
public class OrderSubmitVO {

    private Long orderId;
    private String number;
    private BigDecimal amount;
    private Integer status;
    /** true 表示命中幂等键，返回的是之前那笔订单。 */
    private boolean reused;
}
