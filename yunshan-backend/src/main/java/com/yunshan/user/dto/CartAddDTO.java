package com.yunshan.user.dto;

import lombok.Data;

import javax.validation.constraints.Min;
import javax.validation.constraints.NotNull;

/**
 * 加入购物车。
 */
@Data
public class CartAddDTO {

    @NotNull(message = "菜品 id 不能为空")
    private Long dishId;

    private String flavor;

    @Min(value = 1, message = "数量至少为 1")
    private Integer number = 1;
}
