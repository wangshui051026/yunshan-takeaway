package com.yunshan.shop.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 套餐。
 *
 * <p>与 {@link Dish} 同一条取舍：<b>写权限归 shop 模块独占</b>（N-D04），后台只能看。
 *
 * <p>表里<b>没有 sort 列</b>（不同于 dish），所以套餐顺序按 id 走 —— 新增的排在最后，
 * 这对套餐来说是对的：菜单上套餐数量本来就少，不需要手工拖排序。
 */
@Data
@TableName("setmeal")
public class Setmeal {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String name;
    private Long categoryId;
    private BigDecimal price;
    private String image;
    private String description;
    private Integer status;

    @TableLogic
    private Integer deleted;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private Long createUser;
    private Long updateUser;
}
