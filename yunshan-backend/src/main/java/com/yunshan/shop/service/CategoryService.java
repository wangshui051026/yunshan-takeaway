package com.yunshan.shop.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.shop.dto.CategoryDTO;
import com.yunshan.shop.entity.Category;
import com.yunshan.shop.entity.Dish;
import com.yunshan.shop.mapper.CategoryMapper;
import com.yunshan.shop.mapper.DishMapper;
import com.yunshan.shop.vo.ShopCategoryVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 分类管理（W3）：列表带菜品数、增删改、启停。
 *
 * <p>分类是菜单的骨架，所以删除只有一条硬规则：<b>分类下还有菜就不许删</b>。
 * 级联删菜对商家来说太危险（一次误点整段菜单消失），宁可让他先挪走。
 */
@Service
public class CategoryService {

    private static final Logger log = LoggerFactory.getLogger(CategoryService.class);

    private final CategoryMapper categoryMapper;
    private final DishMapper dishMapper;

    public CategoryService(CategoryMapper categoryMapper, DishMapper dishMapper) {
        this.categoryMapper = categoryMapper;
        this.dishMapper = dishMapper;
    }

    /**
     * @param type 1 菜品分类 / 2 套餐分类；null 表示全要
     */
    public List<ShopCategoryVO> list(Integer type) {
        LambdaQueryWrapper<Category> query = new LambdaQueryWrapper<>();
        if (type != null) {
            query.eq(Category::getType, type);
        }
        query.orderByAsc(Category::getType).orderByAsc(Category::getSort).orderByAsc(Category::getId);
        List<Category> categories = categoryMapper.selectList(query);

        Map<Long, Integer> counts = dishCountByCategory();
        List<ShopCategoryVO> result = new ArrayList<>(categories.size());
        for (Category category : categories) {
            ShopCategoryVO vo = new ShopCategoryVO();
            vo.setId(category.getId());
            vo.setType(category.getType());
            vo.setName(category.getName());
            vo.setSort(category.getSort());
            vo.setStatus(category.getStatus());
            vo.setDishCount(counts.getOrDefault(category.getId(), 0));
            result.add(vo);
        }
        return result;
    }

    @Transactional
    public ShopCategoryVO create(CategoryDTO dto, Integer type) {
        int resolvedType = (type == null || type != 2) ? 1 : 2;
        ensureNameFree(dto.getName().trim(), resolvedType, null);

        Category category = new Category();
        category.setType(resolvedType);
        category.setName(dto.getName().trim());
        category.setSort(dto.getSort() == null ? 0 : dto.getSort());
        category.setStatus(dto.getStatus() == null ? 1 : (dto.getStatus() == 0 ? 0 : 1));
        categoryMapper.insert(category);
        log.info("新增分类 id={} name={} type={}", category.getId(), category.getName(), resolvedType);
        return findOne(category.getId());
    }

    @Transactional
    public ShopCategoryVO update(Long id, CategoryDTO dto) {
        Category category = require(id);
        ensureNameFree(dto.getName().trim(), category.getType(), id);
        category.setName(dto.getName().trim());
        if (dto.getSort() != null) {
            category.setSort(dto.getSort());
        }
        if (dto.getStatus() != null) {
            category.setStatus(dto.getStatus() == 0 ? 0 : 1);
        }
        categoryMapper.updateById(category);
        log.info("编辑分类 id={} name={}", id, category.getName());
        return findOne(id);
    }

    @Transactional
    public void delete(Long id) {
        Category category = require(id);
        Long dishes = dishMapper.selectCount(new LambdaQueryWrapper<Dish>().eq(Dish::getCategoryId, id));
        if (dishes != null && dishes > 0) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "「" + category.getName() + "」下还有 " + dishes + " 道菜，先移走或删掉再删分类");
        }
        categoryMapper.deleteById(id);
        log.info("删除分类 id={} name={}", id, category.getName());
    }

    private Category require(Long id) {
        Category category = id == null ? null : categoryMapper.selectById(id);
        if (category == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "分类不存在或已删除");
        }
        return category;
    }

    /** 同类型下不允许重名：菜单里两个「热销」谁都不知道点哪个。 */
    private void ensureNameFree(String name, Integer type, Long excludeId) {
        LambdaQueryWrapper<Category> query = new LambdaQueryWrapper<Category>()
                .eq(Category::getName, name)
                .eq(Category::getType, type == null ? 1 : type);
        if (excludeId != null) {
            query.ne(Category::getId, excludeId);
        }
        Long exists = categoryMapper.selectCount(query);
        if (exists != null && exists > 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "已经有叫「" + name + "」的分类了");
        }
    }

    private ShopCategoryVO findOne(Long id) {
        for (ShopCategoryVO vo : list(null)) {
            if (vo.getId().equals(id)) {
                return vo;
            }
        }
        return null;
    }

    private Map<Long, Integer> dishCountByCategory() {
        List<Dish> dishes = dishMapper.selectList(
                new LambdaQueryWrapper<Dish>().select(Dish::getCategoryId));
        if (dishes.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, Integer> counts = new HashMap<>();
        for (Dish dish : dishes) {
            counts.merge(dish.getCategoryId(), 1, Integer::sum);
        }
        return counts;
    }
}
