package com.yunshan.shop.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.shop.dto.DishDTO;
import com.yunshan.shop.dto.FlavorDTO;
import com.yunshan.shop.entity.Category;
import com.yunshan.shop.entity.Dish;
import com.yunshan.shop.entity.DishFlavor;
import com.yunshan.shop.mapper.CategoryMapper;
import com.yunshan.shop.mapper.DishFlavorMapper;
import com.yunshan.shop.mapper.DishMapper;
import com.yunshan.shop.mapper.DishStatsMapper;
import com.yunshan.shop.vo.ShopDishVO;
import com.yunshan.user.entity.ShoppingCart;
import com.yunshan.user.mapper.ShoppingCartMapper;
import com.yunshan.user.vo.FlavorGroupVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 菜品管理（W3 商家侧）：列表、详情、新增、编辑、上下架、删除。
 *
 * <p>三条写死的规则，都在这里而不是散在 controller：
 * <ol>
 *   <li><b>下架不删数据</b>：status=0 即可，顾客端菜单自然就看不到了；</li>
 *   <li><b>有在途订单的菜不许删</b>：菜还在锅里，删了厨房小票对不上；</li>
 *   <li><b>删除时清购物车</b>：逻辑删除后购物车里的行会变成永远下不了单的脏数据。</li>
 * </ol>
 */
@Service
public class DishManageService {

    private static final Logger log = LoggerFactory.getLogger(DishManageService.class);

    private static final String OPTIONAL_KEYWORD = "忌口";

    private final DishMapper dishMapper;
    private final CategoryMapper categoryMapper;
    private final DishFlavorMapper dishFlavorMapper;
    private final DishStatsMapper dishStatsMapper;
    private final ShoppingCartMapper shoppingCartMapper;
    private final FlavorService flavorService;
    private final ObjectMapper objectMapper;
    private final com.yunshan.user.service.DishQueryService dishQueryService;

    public DishManageService(DishMapper dishMapper, CategoryMapper categoryMapper,
                            DishFlavorMapper dishFlavorMapper, DishStatsMapper dishStatsMapper,
                            ShoppingCartMapper shoppingCartMapper, FlavorService flavorService,
                            ObjectMapper objectMapper,
                            com.yunshan.user.service.DishQueryService dishQueryService) {
        this.dishMapper = dishMapper;
        this.categoryMapper = categoryMapper;
        this.dishFlavorMapper = dishFlavorMapper;
        this.dishStatsMapper = dishStatsMapper;
        this.shoppingCartMapper = shoppingCartMapper;
        this.flavorService = flavorService;
        this.objectMapper = objectMapper;
        this.dishQueryService = dishQueryService;
    }

    /** 列表：按分类名 + 关键字过滤，按 分类排序 → 菜品排序 → id 排。 */
    public List<ShopDishVO> list(String keyword, Long categoryId) {
        LambdaQueryWrapper<Dish> query = new LambdaQueryWrapper<>();
        if (categoryId != null) {
            query.eq(Dish::getCategoryId, categoryId);
        }
        if (keyword != null && !keyword.trim().isEmpty()) {
            query.like(Dish::getName, keyword.trim());
        }
        query.orderByAsc(Dish::getCategoryId).orderByAsc(Dish::getSort).orderByAsc(Dish::getId);
        List<Dish> dishes = dishMapper.selectList(query);
        if (dishes.isEmpty()) {
            return Collections.emptyList();
        }

        Map<Long, String> categoryNames = categoryNames();
        Map<Long, List<FlavorGroupVO>> flavors = flavorService.groupsOfDishes(
                dishes.stream().map(Dish::getId).collect(Collectors.toList()));
        Map<Long, Integer> sold = toIntMap(dishStatsMapper.soldCounts(), "soldCount");
        Map<Long, Integer> active = toIntMap(dishStatsMapper.activeOrderCounts(), "activeOrders");

        List<ShopDishVO> result = new ArrayList<>(dishes.size());
        for (Dish dish : dishes) {
            result.add(toVO(dish, categoryNames, flavors, sold, active));
        }
        return result;
    }

    public ShopDishVO detail(Long id) {
        Dish dish = requireDish(id);
        Map<Long, List<FlavorGroupVO>> flavors =
                Collections.singletonMap(id, flavorService.groupsOf(id));
        return toVO(dish, categoryNames(), flavors,
                toIntMap(dishStatsMapper.soldCounts(), "soldCount"),
                toIntMap(dishStatsMapper.activeOrderCounts(), "activeOrders"));
    }

    @Transactional
    public ShopDishVO create(DishDTO dto) {
        requireCategory(dto.getCategoryId());
        Dish dish = new Dish();
        dish.setName(dto.getName().trim());
        dish.setCategoryId(dto.getCategoryId());
        dish.setPrice(dto.getPrice());
        dish.setImage(trimToNull(dto.getImage()));
        dish.setDescription(trimToNull(dto.getDescription()));
        dish.setStatus(dto.getStatus() == null ? 1 : (dto.getStatus() == 0 ? 0 : 1));
        dish.setSort(dto.getSort() == null ? 0 : dto.getSort());
        dishMapper.insert(dish);

        saveFlavors(dish.getId(), dto.getFlavors());
        log.info("新增菜品 id={} name={} price={}", dish.getId(), dish.getName(), dish.getPrice());
        evictMenu();
        return detail(dish.getId());
    }

    @Transactional
    public ShopDishVO update(Long id, DishDTO dto) {
        Dish dish = requireDish(id);
        if (dto.getCategoryId() != null) {
            requireCategory(dto.getCategoryId());
        }
        dish.setName(dto.getName().trim());
        dish.setCategoryId(dto.getCategoryId());
        dish.setPrice(dto.getPrice());
        dish.setImage(trimToNull(dto.getImage()));
        dish.setDescription(trimToNull(dto.getDescription()));
        if (dto.getStatus() != null) {
            dish.setStatus(dto.getStatus() == 0 ? 0 : 1);
        }
        if (dto.getSort() != null) {
            dish.setSort(dto.getSort());
        }
        dishMapper.updateById(dish);

        // 口味全量替换：只有显式传了才动，没传字段视为「不改口味」
        if (dto.getFlavors() != null) {
            saveFlavors(id, dto.getFlavors());
        }
        log.info("编辑菜品 id={} name={}", id, dish.getName());
        evictMenu();
        return detail(id);
    }

    /** 上下架：不动其他字段，单独一个动作，避免「编辑时误把停售的菜重新上架」。 */
    @Transactional
    public ShopDishVO setStatus(Long id, Integer status) {
        if (status == null || (status != 0 && status != 1)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "状态只能是 0 停售或 1 起售");
        }
        Dish dish = requireDish(id);
        dish.setStatus(status);
        dishMapper.updateById(dish);
        log.info("菜品 {} → {}", id, status == 1 ? "起售" : "停售");
        // 停售/起售必须立刻反映到顾客菜单，不能等 60 秒 TTL
        evictMenu();
        return detail(id);
    }

    /**
     * 删除（逻辑删除）。有在途订单直接拒；删完顺手清购物车，否则那行数据永远下不了单。
     */
    @Transactional
    public void delete(Long id) {
        Dish dish = requireDish(id);
        Integer active = toIntMap(dishStatsMapper.activeOrderCounts(), "activeOrders").get(id);
        if (active != null && active > 0) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "「" + dish.getName() + "」还有 " + active + " 笔进行中的订单，先处理完再删；只想先停卖可以改成停售");
        }
        dishMapper.deleteById(id);
        dishFlavorMapper.delete(new LambdaQueryWrapper<DishFlavor>().eq(DishFlavor::getDishId, id));
        int cleared = shoppingCartMapper.delete(
                new LambdaQueryWrapper<ShoppingCart>().eq(ShoppingCart::getDishId, id));
        log.info("删除菜品 id={} name={}，清理购物车 {} 行", id, dish.getName(), cleared);
        evictMenu();
    }

    // ---------------- 内部 ----------------

    private Dish requireDish(Long id) {
        Dish dish = id == null ? null : dishMapper.selectById(id);
        if (dish == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "菜品不存在或已删除");
        }
        return dish;
    }

    private void requireCategory(Long categoryId) {
        Category category = categoryId == null ? null : categoryMapper.selectById(categoryId);
        if (category == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "分类不存在，请刷新后重选");
        }
        if (category.getType() != null && category.getType() != 1) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "该分类不是菜品分类");
        }
    }

    /** 全量替换口味：先删后插，顺序按入参下标写进 id，读出来就还是这个顺序。 */
    private void saveFlavors(Long dishId, List<FlavorDTO> flavors) {
        dishFlavorMapper.delete(new LambdaQueryWrapper<DishFlavor>().eq(DishFlavor::getDishId, dishId));
        if (flavors == null || flavors.isEmpty()) {
            return;
        }
        for (FlavorDTO dto : flavors) {
            List<String> values = normalizeValues(dto.getValues());
            if (values.isEmpty()) {
                continue;
            }
            DishFlavor row = new DishFlavor();
            row.setDishId(dishId);
            row.setName(dto.getName().trim());
            try {
                row.setValue(objectMapper.writeValueAsString(values));
            } catch (Exception e) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "口味保存失败：" + dto.getName());
            }
            dishFlavorMapper.insert(row);
        }
    }

    private List<String> normalizeValues(List<String> raw) {
        if (raw == null) {
            return Collections.emptyList();
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String v : raw) {
            if (v != null && !v.trim().isEmpty()) {
                unique.add(v.trim());
            }
        }
        return new ArrayList<>(unique);
    }

    private Map<Long, String> categoryNames() {
        Map<Long, String> map = new LinkedHashMap<>();
        for (Category category : categoryMapper.selectList(null)) {
            map.put(category.getId(), category.getName());
        }
        return map;
    }

    private Map<Long, Integer> toIntMap(List<Map<String, Object>> rows, String key) {
        Map<Long, Integer> map = new LinkedHashMap<>();
        if (rows == null) {
            return map;
        }
        for (Map<String, Object> row : rows) {
            Object id = row.get("dishId");
            Object value = row.get(key);
            if (id instanceof Number && value instanceof Number) {
                map.put(((Number) id).longValue(), ((Number) value).intValue());
            }
        }
        return map;
    }

    private ShopDishVO toVO(Dish dish, Map<Long, String> categoryNames,
                            Map<Long, List<FlavorGroupVO>> flavors,
                            Map<Long, Integer> sold, Map<Long, Integer> active) {
        ShopDishVO vo = new ShopDishVO();
        vo.setId(dish.getId());
        vo.setName(dish.getName());
        vo.setCategoryId(dish.getCategoryId());
        vo.setCategoryName(categoryNames.get(dish.getCategoryId()));
        vo.setPrice(dish.getPrice());
        vo.setImage(dish.getImage());
        vo.setDescription(dish.getDescription());
        vo.setStatus(dish.getStatus());
        vo.setSort(dish.getSort());
        vo.setUpdateTime(dish.getUpdateTime());
        vo.setFlavors(flavors.getOrDefault(dish.getId(), Collections.emptyList()));
        vo.setSoldCount(sold.getOrDefault(dish.getId(), 0));
        vo.setActiveOrders(active.getOrDefault(dish.getId(), 0));
        return vo;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /**
     * 让顾客端菜单缓存立刻失效。
     *
     * <p>菜品的任何写操作（新增/编辑/上下架/删除）都会改变菜单内容，
     * 而菜单有 60 秒缓存兜底。不主动失效的话，商家改完一道菜要等一分钟
     * 才在顾客端看到 —— 演示时这一分钟最难熬。直接调 DishQueryService
     * 而不是自己拼 Redis 键：键的定义只能有一处，否则改名就漏。
     */
    private void evictMenu() {
        try {
            dishQueryService.evictMenuCache();
        } catch (Exception e) {
            // 失效失败不能影响写操作本身 —— 最多等 TTL 自然过期
            log.warn("菜单缓存失效失败，等 TTL 自然过期：{}", e.getMessage());
        }
    }

}
