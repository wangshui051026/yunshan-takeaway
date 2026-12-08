package com.yunshan.shop.dto;

import lombok.Data;

import javax.validation.Valid;
import javax.validation.constraints.DecimalMin;
import javax.validation.constraints.Digits;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;

/**
 * 菜品新增/编辑入参。
 *
 * <p>口味是**全量替换**语义：传了就按传入的顺序覆盖，传空数组等于清空。
 * 用增量语义会让「删掉一个口味值」变得没法表达。
 */
@Data
public class DishDTO {

    @NotBlank(message = "菜品名称不能为空")
    @Size(max = 64, message = "菜品名称最多 64 个字")
    private String name;

    @NotNull(message = "请选择分类")
    private Long categoryId;

    @NotNull(message = "请填写价格")
    @DecimalMin(value = "0.01", message = "价格必须大于 0")
    @Digits(integer = 8, fraction = 2, message = "价格最多两位小数")
    private BigDecimal price;

    @Size(max = 255, message = "图片路径过长")
    private String image;

    @Size(max = 255, message = "描述最多 255 个字")
    private String description;

    /** 1 起售 / 0 停售，不传默认起售 */
    private Integer status;

    private Integer sort;

    /** 口味分组，可为空 */
    @Valid
    private List<FlavorDTO> flavors;
}
