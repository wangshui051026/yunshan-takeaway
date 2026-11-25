package com.yunshan.user.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yunshan.shop.entity.Category;
import com.yunshan.shop.entity.Dish;
import com.yunshan.shop.mapper.CategoryMapper;
import com.yunshan.shop.mapper.DishMapper;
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

    public DishQueryService(CategoryMapper categoryMapper, DishMapper dishMapper) {
        this.categoryMapper = categoryMapper;
        this.dishMapper = dishMapper;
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

        Map<Long, List<Dish>> grouped = new LinkedHashMap<>();
        for (Dish dish : dishes) {
            grouped.computeIfAbsent(dish.getCategoryId(), k -> new ArrayList<>()).add(dish);
        }

        List<MenuCategoryVO> result = new ArrayList<>();
        for (Category category : categories) {
            List<Dish> items = grouped.get(category.getId());
            if (items == null || items.isEmpty()) {
                continue;
            }
            result.add(new MenuCategoryVO(category.getId(), category.getName(), category.getType(), items));
        }
        return result;
    }
}
