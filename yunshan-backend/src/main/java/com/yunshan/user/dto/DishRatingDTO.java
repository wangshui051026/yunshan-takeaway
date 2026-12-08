package com.yunshan.user.dto;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 菜品评分汇总（一次聚合查询的结果）。
 */
@Data
public class DishRatingDTO {

    private Long dishId;
    private BigDecimal rating;
    private Integer reviewCount;
}
