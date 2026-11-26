package com.yunshan.user.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yunshan.shop.entity.Category;
import com.yunshan.shop.entity.Dish;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.shop.mapper.CategoryMapper;
import com.yunshan.shop.mapper.DishMapper;
import com.yunshan.user.dto.DishRatingDTO;
import com.yunshan.user.vo.DishVO;
import com.yunshan.user.vo.MenuCategoryVO;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 菜品浏览（user 端只读 dish，写权限在 shop 模块）。
 */
@Service
public class DishQueryService {

    private final CategoryMapper categoryMapper;
    private final DishMapper dishMapper;
    private final ReviewService reviewService;

    public DishQueryService(CategoryMapper categoryMapper, DishMapper dishMapper,
                            ReviewService reviewService) {
        this.categoryMapper = categoryMapper;
        this.dishMapper = dishMapper;
        this.reviewService = reviewService;
    }

    /** 菜单：仅返回启用分类与起售菜品，按 sort 升序。 */
    public List<MenuCategoryVO> menu() {
        List<Category> categories = categoryMapper.selectList(
                new LambdaQueryWrapper<Category>()
                        .eq(Category::getStatus, 1)
                        .orderByAsc(Category::getSort));
        List<Dish> dishes = dishMapper.selectList(
                new LambdaQueryWrapper<Dish>()
                        .eq(Dish::getStatus, 1)
                        .orderByAsc(Dish::getSort));

        // 评分汇总一次查完，避免每道菜再查一次（N+1）
        Map<Long, DishRatingDTO> ratings = reviewService.ratingMap();

        Map<Long, List<DishVO>> grouped = new LinkedHashMap<>();
        for (Dish dish : dishes) {
            grouped.computeIfAbsent(dish.getCategoryId(), k -> new ArrayList<>()).add(toVO(dish, ratings.get(dish.getId())));
        }

        List<MenuCategoryVO> result = new ArrayList<>();
        for (Category category : categories) {
            List<DishVO> items = grouped.get(category.getId());
            if (items == null || items.isEmpty()) {
                continue;
            }
            result.add(new MenuCategoryVO(category.getId(), category.getName(), category.getType(), items));
        }
        return result;
    }

    /** 单个菜品详情（含评分），供详情页使用。 */
    public DishVO detail(Long dishId) {
        Dish dish = dishMapper.selectById(dishId);
        if (dish == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "菜品不存在");
        }
        return toVO(dish, reviewService.ratingMap().get(dishId));
    }

    private DishVO toVO(Dish dish, DishRatingDTO rating) {
        DishVO vo = new DishVO();
        vo.setId(dish.getId());
        vo.setName(dish.getName());
        vo.setCategoryId(dish.getCategoryId());
        vo.setPrice(dish.getPrice());
        vo.setImage(dish.getImage());
        vo.setDescription(dish.getDescription());
        vo.setStatus(dish.getStatus());
        vo.setSort(dish.getSort());
        if (rating != null) {
            vo.setRating(rating.getRating());
            vo.setReviewCount(rating.getReviewCount());
        } else {
            vo.setReviewCount(0);
        }
        return vo;
    }
}
