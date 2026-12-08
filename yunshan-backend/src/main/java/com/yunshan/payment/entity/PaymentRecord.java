package com.yunshan.payment.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 支付流水。order_id 唯一，保证"一单最多一条支付记录"。
 */
@Data
@TableName("payment_record")
public class PaymentRecord {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long orderId;
    private String orderNumber;
    private String payNo;
    private String tradeNo;
    private BigDecimal amount;
    private Integer payMethod;
    private Integer status;
    private LocalDateTime payTime;
    private String idempotencyKey;
    private LocalDateTime createTime;
}
