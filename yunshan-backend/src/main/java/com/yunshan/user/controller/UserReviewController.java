package com.yunshan.user.controller;

import com.yunshan.common.result.Result;
import com.yunshan.user.service.ReviewService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 菜品评价（U-03 评价查看）。写评价在 W3 之后开放。
 */
@RestController
@RequestMapping("/api/user/dish")
public class UserReviewController {

    private final ReviewService reviewService;

    public UserReviewController(ReviewService reviewService) {
        this.reviewService = reviewService;
    }

    @GetMapping("/{id}/reviews")
    public Result<Map<String, Object>> reviews(@PathVariable Long id) {
        return Result.ok(reviewService.detail(id));
    }
}
