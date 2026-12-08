package com.yunshan.user.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.common.util.MoneyUtils;
import com.yunshan.shop.entity.Dish;
import com.yunshan.shop.entity.Setmeal;
import com.yunshan.shop.entity.SetmealDish;
import com.yunshan.shop.mapper.DishMapper;
import com.yunshan.shop.mapper.SetmealDishMapper;
import com.yunshan.shop.mapper.SetmealMapper;
import com.yunshan.user.vo.SetmealVO;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 顾客端套餐浏览（只读，写权限在 shop 模块，N-D04）。
 *
 * <p>菜单接口只填名称与份数，详情才补图片与单价 —— 与菜品「菜单只给 hasFlavor、
 * 详情才给分组」是同一条取舍：列表页不该为 2 个套餐各查一遍菜品表。
 */
@Service
public class SetmealQueryService {

    private final SetmealMapper setmealMapper;
    private final SetmealDishMapper setmealDishMapper;
    private final DishMapper dishMapper;

    public SetmealQueryService(SetmealMapper setmealMapper, SetmealDishMapper setmealDishMapper,
                               DishMapper dishMapper) {
        this.setmealMapper = setmealMapper;
        this.setmealDishMapper = setmealDishMapper;
        this.dishMapper = dishMapper;
    }

    /** 在售套餐（status=1），按分类 → id 排。 */
    public List<Setmeal> listOnSale() {
        return setmealMapper.selectList(new LambdaQueryWrapper<Setmeal>()
                .eq(Setmeal::getStatus, 1)
                .orderByAsc(Setmeal::getCategoryId)
                .orderByAsc(Setmeal::getId));
    }

    /** 菜单用：返回 setmealId → 列表，明细只带名称与份数（一次批量查完，不做 N+1）。 */
    public Map<Long, List<SetmealVO>> menuMap(List<Setmeal> setmeals) {
        if (setmeals == null || setmeals.isEmpty()) {
            return Collections.emptyMap();
        }
        List<Long> ids = setmeals.stream().map(Setmeal::getId).collect(Collectors.toList());
        Map<Long, List<SetmealDish>> items = itemsOf(ids);
        Map<Long, List<SetmealVO>> grouped = new LinkedHashMap<>();
        for (Setmeal setmeal : setmeals) {
            SetmealVO vo = build(setmeal, items.getOrDefault(setmeal.getId(), Collections.emptyList()), false);
            grouped.computeIfAbsent(setmeal.getCategoryId(), k -> new ArrayList<>()).add(vo);
        }
        return grouped;
    }

    /** 套餐详情：补齐内含菜品的图片与单价，算好「原价 / 省多少」。 */
    public SetmealVO detail(Long setmealId) {
        Setmeal setmeal = setmealId == null ? null : setmealMapper.selectById(setmealId);
        if (setmeal == null || setmeal.getStatus() == null || setmeal.getStatus() != 1) {
            // 停售与不存在对顾客是同一件事：别泄露"这里本来有个下架的套餐"
            throw new BusinessException(ErrorCode.NOT_FOUND, "套餐不存在或已下架");
        }
        List<SetmealDish> rows = itemsOf(Collections.singletonList(setmealId))
                .getOrDefault(setmealId, Collections.emptyList());
        return build(setmeal, rows, true);
    }

    private SetmealVO build(Setmeal setmeal, List<SetmealDish> rows, boolean withDetail) {
        SetmealVO vo = new SetmealVO();
        vo.setId(setmeal.getId());
        vo.setName(setmeal.getName());
        vo.setCategoryId(setmeal.getCategoryId());
        vo.setPrice(setmeal.getPrice());
        vo.setImage(setmeal.getImage());
        vo.setDescription(setmeal.getDescription());
        vo.setStatus(setmeal.getStatus());
        vo.setDishKinds(rows.size());

        List<SetmealVO.Item> items = new ArrayList<>(rows.size());
        BigDecimal original = MoneyUtils.zero();
        for (SetmealDish row : rows) {
            SetmealVO.Item item = new SetmealVO.Item();
            item.setDishId(row.getDishId());
            item.setName(row.getName());
            item.setCopies(row.getCopies());
            if (withDetail) {
                item.setPrice(row.getPrice());
                Dish dish = dishMapper.selectById(row.getDishId());
                item.setImage(dish == null ? null : dish.getImage());
            }
            items.add(item);
            original = MoneyUtils.add(original, MoneyUtils.multiply(row.getPrice(), row.getCopies()));
        }
        vo.setDishes(items);
        vo.setOriginalPrice(original);
        vo.setDiscount(MoneyUtils.subtract(original, setmeal.getPrice()));
        return vo;
    }

    private Map<Long, List<SetmealDish>> itemsOf(List<Long> setmealIds) {
        if (setmealIds == null || setmealIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<SetmealDish> rows = setmealDishMapper.selectList(
                new LambdaQueryWrapper<SetmealDish>()
                        .in(SetmealDish::getSetmealId, setmealIds)
                        .orderByAsc(SetmealDish::getId));
        Map<Long, List<SetmealDish>> grouped = new LinkedHashMap<>();
        for (SetmealDish row : rows) {
            grouped.computeIfAbsent(row.getSetmealId(), k -> new ArrayList<>()).add(row);
        }
        return grouped;
    }
}
