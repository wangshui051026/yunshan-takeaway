package com.yunshan.shop.dto;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Size;

/**
 * 分类新增/编辑入参。type 固定由路径决定（1 菜品 / 2 套餐），不从 body 取，
 * 免得前端传错把菜品分类改成套餐分类。
 */
@Data
public class CategoryDTO {

    @NotBlank(message = "分类名称不能为空")
    @Size(max = 32, message = "分类名称最多 32 个字")
    private String name;

    private Integer sort;

    /** 1 启用 / 0 禁用 */
    private Integer status;
}
