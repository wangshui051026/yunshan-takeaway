package com.yunshan.user.dto;

import lombok.Data;

import javax.validation.constraints.Min;

/**
 * 加入购物车。
 *
 * <p><b>dishId 与 setmealId 二选一</b>：互斥关系由 Service 校验（{@code 400} 带明确中文提示），
 * 不在此处用 {@code @NotNull} 硬绑 —— 两个字段都留着 null 的组合只有一种合法形态，
 * 但 Bean Validation 表达「恰好一个」需要自定义校验器，收益不抵成本。
 */
@Data
public class CartAddDTO {

    /** 菜品 id；加套餐时不传。 */
    private Long dishId;

    /** 套餐 id；加菜品时不传。 */
    private Long setmealId;

    /** 只有菜品有口味，套餐恒为 null。 */
    private String flavor;

    @Min(value = 1, message = "数量至少为 1")
    private Integer number = 1;
}
