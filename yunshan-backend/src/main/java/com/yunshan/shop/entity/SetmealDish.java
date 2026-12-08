package com.yunshan.shop.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 套餐内含菜品（套餐与菜品的关系行）。
 *
 * <p>{@code name} / {@code price} 是<b>保存那一刻的快照</b>：套餐内容一旦定下来，
 * 后面菜品调价不该悄悄改变「这个套餐原本包含什么、值多少钱」。
 * 快照用于计算「单品合计 vs 套餐价」的差额，也用于厨房小票展开。
 */
@Data
@TableName("setmeal_dish")
public class SetmealDish {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long setmealId;
    private Long dishId;
    private String name;
    private BigDecimal price;
    private Integer copies;
}
