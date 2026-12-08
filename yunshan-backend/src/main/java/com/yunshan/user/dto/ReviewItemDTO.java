package com.yunshan.user.dto;

import lombok.Data;

import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Size;

/**
 * 单条菜品评分。
 *
 * <p>只允许给该订单里<b>真实出现过</b>的菜打分（Service 会核），
 * 否则顾客可以给自己没买的菜刷分。
 */
@Data
public class ReviewItemDTO {

    @NotNull(message = "菜品 id 不能为空")
    private Long dishId;

    @NotNull(message = "请打分")
    @Min(value = 1, message = "评分最低 1 星")
    @Max(value = 5, message = "评分最高 5 星")
    private Integer rating;

    @Size(max = 255, message = "评价最多 255 个字")
    private String content;
}
