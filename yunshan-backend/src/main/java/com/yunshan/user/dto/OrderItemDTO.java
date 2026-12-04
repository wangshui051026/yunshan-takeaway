package com.yunshan.user.dto;

import lombok.Data;

import javax.validation.constraints.Min;
import java.math.BigDecimal;

/**
 * 下单明细项：只传 id 与数量，价格一律由后端从 DB 重算。
 *
 * <p>{@code dishId} 与 {@code setmealId} 二选一（互斥由 Service 校验并给中文提示）。
 */
@Data
public class OrderItemDTO {

    private Long dishId;

    private Long setmealId;

    /** 只有菜品有口味；套餐恒为 null。 */
    private String flavor;

    @Min(value = 1, message = "数量至少为 1")
    private Integer number = 1;

    /** 前端展示价，仅用于金额一致性校验，不作为入库依据。 */
    private BigDecimal amount;
}
