package com.yunshan.user.dto;

import lombok.Data;

import javax.validation.Valid;
import javax.validation.constraints.NotEmpty;
import java.util.List;

/**
 * 一次提交一整单的评价：逐菜打分。
 *
 * <p>为什么不是「一次一菜」：顾客点完外卖坐下来评分，是把这一单的菜一起打一遍；
 * 分成 N 次请求会让「提交」按钮变成 N 个，而且中途失败只写进去一半。
 */
@Data
public class OrderReviewDTO {

    @Valid
    @NotEmpty(message = "请至少给一道菜打分")
    private List<ReviewItemDTO> items;
}
