package com.yunshan.user.dto;

import lombok.Data;

/**
 * 支付请求。idempotencyKey 用于同一个支付按钮被连点时只成功一次。
 */
@Data
public class PayDTO {

    /** 1 模拟微信 2 模拟余额。 */
    private Integer payMethod;

    private String idempotencyKey;
}
