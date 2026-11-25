package com.yunshan.user.dto;

import lombok.Data;

import javax.validation.constraints.Min;
import javax.validation.constraints.NotNull;
import java.math.BigDecimal;

/**
 * 下单明细项：只传 id 与数量，价格一律由后端从 DB 重算。
 */
@Data
public class OrderItemDTO {

    @NotNull(message = "菜品 id 不能为空")
    private Long dishId;

    private String flavor;

    @Min(value = 1, message = "数量至少为 1")
    private Integer number = 1;

    /** 前端展示价，仅用于金额一致性校验，不作为入库依据。 */
    private BigDecimal amount;
}
