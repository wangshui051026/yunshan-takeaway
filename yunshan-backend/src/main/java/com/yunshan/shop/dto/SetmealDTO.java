package com.yunshan.shop.dto;

import lombok.Data;

import javax.validation.Valid;
import javax.validation.constraints.DecimalMin;
import javax.validation.constraints.Digits;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotEmpty;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;

/**
 * 套餐新增/编辑入参。
 *
 * <p>与 {@link DishDTO} 的两点不同，都是刻意的：
 * <ul>
 *   <li><b>内含菜品必填</b>：没有菜的套餐是个空壳，卖出去厨房不知道做什么；</li>
 *   <li><b>没有 flavors</b>：套餐不选规格。套餐里每道菜的口味诉求走订单备注，
 *       硬塞一套口味树会让「辣度」这个词同时指向套餐和套餐里的菜。</li>
 * </ul>
 *
 * <p>内含菜品是<b>全量替换</b>语义（传了就以传入为准），和菜品口味保持一致。
 */
@Data
public class SetmealDTO {

    @NotBlank(message = "套餐名称不能为空")
    @Size(max = 64, message = "套餐名称最多 64 个字")
    private String name;

    @NotNull(message = "请选择套餐分类")
    private Long categoryId;

    @NotNull(message = "请填写套餐价")
    @DecimalMin(value = "0.01", message = "套餐价必须大于 0")
    @Digits(integer = 8, fraction = 2, message = "套餐价最多两位小数")
    private BigDecimal price;

    @Size(max = 255, message = "图片路径过长")
    private String image;

    @Size(max = 255, message = "描述最多 255 个字")
    private String description;

    /** 1 起售 / 0 停售，不传默认起售。 */
    private Integer status;

    /** 内含菜品，至少一项。 */
    @Valid
    @NotEmpty(message = "套餐至少要包含一道菜")
    private List<SetmealDishDTO> dishes;
}
