package com.yunshan.shop.dto;

import lombok.Data;

import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotNull;

/**
 * 套餐里的一个条目：哪道菜、几份。
 *
 * <p>份数上限 99 与菜品详情页的份数步进器同一口径：厨房按单炒，超过 99 份不是套餐该解决的事。
 */
@Data
public class SetmealDishDTO {

    @NotNull(message = "菜品 id 不能为空")
    private Long dishId;

    @Min(value = 1, message = "份数至少为 1")
    @Max(value = 99, message = "份数最多 99")
    private Integer copies = 1;
}
