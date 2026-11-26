package com.yunshan.shop.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 菜品评价（第 16 张表，N-D06）。
 */
@Data
@TableName("dish_review")
public class DishReview {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long dishId;
    private Long userId;
    private String nickname;
    private Integer rating;
    private String content;
    private LocalDateTime createTime;
}
