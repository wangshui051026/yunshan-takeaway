package com.yunshan.shop.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 菜品口味组：一行一个分组，{@code value} 是 JSON 数组字符串，如 ["微辣","中辣"]。
 */
@Data
@TableName("dish_flavor")
public class DishFlavor {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long dishId;

    /** 分组名：辣度 / 忌口 / 主食选择 */
    private String name;

    /** 可选值 JSON 数组原文 */
    private String value;
}
