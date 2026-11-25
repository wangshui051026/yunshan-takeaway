package com.yunshan.user.dto;

import lombok.Data;

import javax.validation.Valid;
import javax.validation.constraints.NotEmpty;
import javax.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.List;

/**
 * 提交订单。
 *
 * <p>amount 是前端看到的合计，只用于"金额被篡改"检测：与后端重算结果不一致直接拒绝。
 * idempotencyKey 由端上生成（如 uuid），重复提交同一 key 只会产生一笔订单。
 */
@Data
public class OrderSubmitDTO {

    @NotNull(message = "地址不能为空")
    private Long addressBookId;

    @Valid
    @NotEmpty(message = "订单不能为空")
    private List<OrderItemDTO> items;

    private String remark;

    /** 1 模拟微信 2 模拟余额。 */
    private Integer payMethod = 1;

    private BigDecimal amount;

    private String idempotencyKey;

    /** 下单后是否清空购物车。 */
    private Boolean clearCart = Boolean.TRUE;
}
