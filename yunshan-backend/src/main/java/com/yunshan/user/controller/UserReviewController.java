package com.yunshan.user.controller;

import com.yunshan.common.interceptor.AuthInterceptor;
import com.yunshan.common.result.Result;
import com.yunshan.user.dto.OrderReviewDTO;
import com.yunshan.user.service.ReviewService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.util.Map;

/**
 * 菜品评价：查看（U-03）+ 写评（W5）。
 *
 * <p>写评挂在订单路径下而不是 {@code /dish/{id}/review}：评价的合法来源是一笔已完成的订单，
 * 用订单做资源定位，天然就带上了「评的是哪一单」这层语义。
 */
@RestController
@RequestMapping("/api/user")
public class UserReviewController {

    private final ReviewService reviewService;

    public UserReviewController(ReviewService reviewService) {
        this.reviewService = reviewService;
    }

    @GetMapping("/dish/{id}/reviews")
    public Result<Map<String, Object>> reviews(@PathVariable Long id) {
        return Result.ok(reviewService.detail(id));
    }

    /** 提交整单评价：一次把这一单的菜都打上分。 */
    @PostMapping("/order/{id}/review")
    public Result<Map<String, Object>> write(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                             @PathVariable Long id,
                                             @Valid @RequestBody OrderReviewDTO dto) {
        int written = reviewService.write(userId, id, dto);
        return Result.ok(new java.util.LinkedHashMap<String, Object>() {{
            put("written", written);
        }});
    }
}
