package com.yunshan.user.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 订单主表。状态见 {@link com.yunshan.common.constant.OrderStatus}。
 */
@Data
@TableName("orders")
public class Order {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String number;
    private Integer status;
    private Long userId;
    private Long addressBookId;
    private String consignee;
    private String phone;
    private String address;
    private BigDecimal amount;
    private String remark;
    private Integer payMethod;
    private LocalDateTime orderTime;
    private LocalDateTime checkoutTime;
    private LocalDateTime cancelTime;
    private String cancelReason;
    private LocalDateTime deliveryTime;
    private LocalDateTime completeTime;
    private String idempotencyKey;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
