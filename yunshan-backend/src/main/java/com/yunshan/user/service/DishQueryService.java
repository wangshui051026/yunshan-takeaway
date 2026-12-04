package com.yunshan.user.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.shop.entity.Category;
import com.yunshan.shop.entity.Dish;
import com.yunshan.shop.entity.Setmeal;
import com.yunshan.shop.mapper.CategoryMapper;
import com.yunshan.shop.mapper.DishMapper;
import com.yunshan.shop.service.FlavorService;
import com.yunshan.user.dto.DishRatingDTO;
import com.yunshan.user.vo.DishVO;
import com.yunshan.user.vo.MenuCategoryVO;
import com.yunshan.user.vo.SetmealVO;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 菜品与套餐浏览（user 端只读 dish / setmeal，写权限在 shop 模块）。
 *
 * <p>菜单是一个数组，分类顺序由 {@code category.sort} 单点决定：菜品分类填 {@code dishes}，
 * 套餐分类填 {@code setmeals}。曾经想过返回两套数组（菜品分类 / 套餐分类）让前端自己拼，
 * 但那样排序规则会跑到 JS 里，之后调顺序要改两个地方。
 */
@Service
public class DishQueryService {

    private static final int CATEGORY_TYPE_DISH = 1;

    private final CategoryMapper categoryMapper;
    private final DishMapper dishMapper;
    private final ReviewService reviewService;
    private final FlavorService flavorService;
    private final SetmealQueryService setmealQueryService;

    public DishQueryService(CategoryMapper categoryMapper, DishMapper dishMapper,
                            ReviewService reviewService, FlavorService flavorService,
                            SetmealQueryService setmealQueryService) {
        this.categoryMapper = categoryMapper;
        this.dishMapper = dishMapper;
        this.reviewService = reviewService;
        this.flavorService = flavorService;
        this.setmealQueryService = setmealQueryService;
    }

    /** 菜单：仅返回启用分类、起售菜品与起售套餐，按 sort 升序。 */
    public List<MenuCategoryVO> menu() {
        List<Category> categories = categoryMapper.selectList(
                new LambdaQueryWrapper<Category>()
                        .eq(Category::getStatus, 1)
                        .orderByAsc(Category::getSort)
                        .orderByAsc(Category::getId));

        Map<Long, List<DishVO>> dishesByCategory = dishGroups();
        Map<Long, List<SetmealVO>> setmealsByCategory =
                setmealQueryService.menuMap(setmealQueryService.listOnSale());

        List<MenuCategoryVO> result = new ArrayList<>();
        for (Category category : categories) {
            List<DishVO> dishes = dishesByCategory.get(category.getId());
            List<SetmealVO> setmeals = setmealsByCategory.get(category.getId());
            boolean hasDishes = dishes != null && !dishes.isEmpty();
            boolean hasSetmeals = setmeals != null && !setmeals.isEmpty();
            if (!hasDishes && !hasSetmeals) {
                // 空分类整段不出现：菜单上一行空标题只会让顾客以为加载失败
                continue;
            }
            MenuCategoryVO vo = new MenuCategoryVO(category.getId(), category.getName(), category.getType(),
                    hasDishes ? dishes : new ArrayList<>());
            if (hasSetmeals) {
                vo.setSetmeals(setmeals);
            }
            result.add(vo);
        }
        return result;
    }

    /** 单个菜品详情（含评分与口味），供详情页使用。 */
    public DishVO detail(Long dishId) {
        Dish dish = dishMapper.selectById(dishId);
        if (dish == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "菜品不存在");
        }
        DishVO vo = toVO(dish, reviewService.ratingMap().get(dishId));
        // 口味只在详情页用得上，菜单列表不带（21 道菜就是 21 次多余查询的起点）
        vo.setFlavors(flavorService.groupsOf(dishId));
        return vo;
    }

    /** 在售菜品按分类分组；评分与「是否需选规格」各查一次，避免 N+1。 */
    private Map<Long, List<DishVO>> dishGroups() {
        List<Dish> dishes = dishMapper.selectList(
                new LambdaQueryWrapper<Dish>()
                        .eq(Dish::getStatus, 1)
                        .orderByAsc(Dish::getSort)
                        .orderByAsc(Dish::getId));
        if (dishes.isEmpty()) {
            return new LinkedHashMap<>();
        }
        Map<Long, DishRatingDTO> ratings = reviewService.ratingMap();
        Set<Long> withFlavor = flavorService.dishIdsWithFlavor(
                dishes.stream().map(Dish::getId).collect(Collectors.toList()));

        Map<Long, List<DishVO>> grouped = new LinkedHashMap<>();
        for (Dish dish : dishes) {
            DishVO vo = toVO(dish, ratings.get(dish.getId()));
            vo.setHasFlavor(withFlavor.contains(dish.getId()));
            grouped.computeIfAbsent(dish.getCategoryId(), k -> new ArrayList<>()).add(vo);
        }
        return grouped;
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
