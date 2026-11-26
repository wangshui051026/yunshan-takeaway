package com.yunshan.user.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.shop.entity.Dish;
import com.yunshan.shop.entity.DishReview;
import com.yunshan.shop.mapper.DishMapper;
import com.yunshan.shop.mapper.DishReviewMapper;
import com.yunshan.user.dto.DishRatingDTO;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 菜品评价查询：菜单要评分汇总，详情页要评论列表。
 */
@Service
public class ReviewService {

    private static final int LIST_LIMIT = 30;

    private final DishReviewMapper dishReviewMapper;
    private final DishMapper dishMapper;

    public ReviewService(DishReviewMapper dishReviewMapper, DishMapper dishMapper) {
        this.dishReviewMapper = dishReviewMapper;
        this.dishMapper = dishMapper;
    }

    /** 所有菜品的评分汇总，key = dishId；菜单页一次查完，避免 N+1。 */
    public Map<Long, DishRatingDTO> ratingMap() {
        List<DishRatingDTO> rows = dishReviewMapper.selectRatingSummary();
        Map<Long, DishRatingDTO> map = new LinkedHashMap<>();
        for (DishRatingDTO row : rows) {
            map.put(row.getDishId(), row);
        }
        return map;
    }

    public Map<String, Object> detail(Long dishId) {
        Dish dish = dishMapper.selectById(dishId);
        if (dish == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "菜品不存在");
        }
        List<DishReview> list = dishReviewMapper.selectList(
                new LambdaQueryWrapper<DishReview>()
                        .eq(DishReview::getDishId, dishId)
                        .orderByDesc(DishReview::getCreateTime)
                        .last("LIMIT " + LIST_LIMIT));

        int count = list.size();
        BigDecimal sum = BigDecimal.ZERO;
        int[] distribution = new int[6];
        for (DishReview review : list) {
            int rating = review.getRating() == null ? 5 : review.getRating();
            sum = sum.add(BigDecimal.valueOf(rating));
            if (rating >= 1 && rating <= 5) {
                distribution[rating]++;
            }
        }
        BigDecimal average = count == 0
                ? null
                : sum.divide(BigDecimal.valueOf(count), 1, BigDecimal.ROUND_HALF_UP);

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("dishId", dishId);
        summary.put("dishName", dish.getName());
        summary.put("rating", average);
        summary.put("reviewCount", count);
        summary.put("distribution", distribution);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("summary", summary);
        result.put("list", count == 0 ? Collections.emptyList() : list);
        return result;
    }
}
