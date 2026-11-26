package com.yunshan.user.dto;

import lombok.Data;

import javax.validation.constraints.NotNull;

/**
 * 修改购物车某行数量（<=0 等价删除）。
 */
@Data
public class CartNumberDTO {

    @NotNull(message = "购物车条目 id 不能为空")
    private Long cartId;

    @NotNull(message = "数量不能为空")
    private Integer number;
}
