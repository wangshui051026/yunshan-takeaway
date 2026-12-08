package com.yunshan.shop.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.common.util.MoneyUtils;
import com.yunshan.shop.dto.SetmealDTO;
import com.yunshan.shop.dto.SetmealDishDTO;
import com.yunshan.shop.entity.Category;
import com.yunshan.shop.entity.Dish;
import com.yunshan.shop.entity.Setmeal;
import com.yunshan.shop.entity.SetmealDish;
import com.yunshan.shop.mapper.CategoryMapper;
import com.yunshan.shop.mapper.DishMapper;
import com.yunshan.shop.mapper.DishStatsMapper;
import com.yunshan.shop.mapper.SetmealDishMapper;
import com.yunshan.shop.mapper.SetmealMapper;
import com.yunshan.shop.vo.ShopSetmealVO;
import com.yunshan.user.entity.ShoppingCart;
import com.yunshan.user.mapper.ShoppingCartMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 套餐管理（W5 商家侧）：列表、详情、新增、编辑、上下架、删除。
 *
 * <p>规则与 {@link DishManageService} 刻意保持一致，因为商家的心智模型是同一套：
 * <ol>
 *   <li><b>停售 ≠ 删除</b>：status=0 顾客端就看不到了，历史订单与统计都留着；</li>
 *   <li><b>有在途订单（1/2/3/4）的套餐不许删</b>：套餐还在厨房里，删了小票对不上；</li>
 *   <li><b>删除时清购物车</b>：逻辑删除后购物车里那行永远下不了单，是纯脏数据。</li>
 * </ol>
 *
 * <p>套餐独有的一条：<b>套餐价不得高于单品合计</b>。套餐比单点还贵不是「自由定价」，
 * 是标错价——顾客一眼能算出来，卖一单挨一次投诉。
 */
@Service
public class SetmealManageService {

    private static final Logger log = LoggerFactory.getLogger(SetmealManageService.class);

    private static final int CATEGORY_TYPE_SETMEAL = 2;

    private final SetmealMapper setmealMapper;
    private final SetmealDishMapper setmealDishMapper;
    private final DishMapper dishMapper;
    private final CategoryMapper categoryMapper;
    private final DishStatsMapper dishStatsMapper;
    private final ShoppingCartMapper shoppingCartMapper;
    private final com.yunshan.user.service.DishQueryService dishQueryService;

    public SetmealManageService(SetmealMapper setmealMapper, SetmealDishMapper setmealDishMapper,
                                DishMapper dishMapper, CategoryMapper categoryMapper,
                                DishStatsMapper dishStatsMapper, ShoppingCartMapper shoppingCartMapper,
                                com.yunshan.user.service.DishQueryService dishQueryService) {
        this.setmealMapper = setmealMapper;
        this.setmealDishMapper = setmealDishMapper;
        this.dishMapper = dishMapper;
        this.categoryMapper = categoryMapper;
        this.dishStatsMapper = dishStatsMapper;
        this.shoppingCartMapper = shoppingCartMapper;
        this.dishQueryService = dishQueryService;
    }

    /** 列表：按分类 + 关键字过滤，分类聚在前。 */
    public List<ShopSetmealVO> list(String keyword, Long categoryId) {
        LambdaQueryWrapper<Setmeal> query = new LambdaQueryWrapper<>();
        if (categoryId != null) {
            query.eq(Setmeal::getCategoryId, categoryId);
        }
        if (keyword != null && !keyword.trim().isEmpty()) {
            query.like(Setmeal::getName, keyword.trim());
        }
        // setmeal 表没有 sort 列，顺序按分类 → id（新的排后面，符合"套餐越加越多"的直觉）
        query.orderByAsc(Setmeal::getCategoryId).orderByAsc(Setmeal::getId);
        List<Setmeal> setmeals = setmealMapper.selectList(query);
        if (setmeals.isEmpty()) {
            return Collections.emptyList();
        }

        Map<Long, String> categoryNames = categoryNames();
        Map<Long, List<SetmealDish>> items = itemsOf(
                setmeals.stream().map(Setmeal::getId).collect(Collectors.toList()));
        Map<Long, Dish> dishes = dishMap(items);
        Map<Long, Integer> sold = toIntMap(dishStatsMapper.setmealSoldCounts(), "soldCount", "setmealId");
        Map<Long, Integer> active = toIntMap(dishStatsMapper.setmealActiveOrderCounts(),
                "activeOrders", "setmealId");

        List<ShopSetmealVO> result = new ArrayList<>(setmeals.size());
        for (Setmeal setmeal : setmeals) {
            result.add(toVO(setmeal, categoryNames, items.getOrDefault(setmeal.getId(), Collections.emptyList()),
                    dishes, sold.getOrDefault(setmeal.getId(), 0),
                    active.getOrDefault(setmeal.getId(), 0)));
        }
        return result;
    }

    public ShopSetmealVO detail(Long id) {
        Setmeal setmeal = require(id);
        List<SetmealDish> items = itemsOf(Collections.singletonList(id))
                .getOrDefault(id, Collections.emptyList());
        Map<Long, Integer> sold = toIntMap(dishStatsMapper.setmealSoldCounts(), "soldCount", "setmealId");
        Map<Long, Integer> active = toIntMap(dishStatsMapper.setmealActiveOrderCounts(),
                "activeOrders", "setmealId");
        return toVO(setmeal, categoryNames(), items, dishMap(
                        Collections.singletonMap(id, items)),
                sold.getOrDefault(id, 0), active.getOrDefault(id, 0));
    }

    @Transactional
    public ShopSetmealVO create(SetmealDTO dto) {
        requireCategory(dto.getCategoryId());
        List<SetmealDish> items = buildItems(dto.getDishes());
        BigDecimal original = originalPrice(items);
        ensurePriceSane(dto.getPrice(), original);

        Setmeal setmeal = new Setmeal();
        setmeal.setName(dto.getName().trim());
        setmeal.setCategoryId(dto.getCategoryId());
        setmeal.setPrice(MoneyUtils.normalize(dto.getPrice()));
        setmeal.setImage(trimToNull(dto.getImage()));
        setmeal.setDescription(trimToNull(dto.getDescription()));
        setmeal.setStatus(dto.getStatus() == null ? 1 : (dto.getStatus() == 0 ? 0 : 1));
        setmealMapper.insert(setmeal);

        replaceItems(setmeal.getId(), items);
        log.info("新增套餐 id={} name={} price={} items={}", setmeal.getId(), setmeal.getName(),
                setmeal.getPrice(), items.size());
        evictMenu();
        return detail(setmeal.getId());
    }

    @Transactional
    public ShopSetmealVO update(Long id, SetmealDTO dto) {
        Setmeal setmeal = require(id);
        if (dto.getCategoryId() != null) {
            requireCategory(dto.getCategoryId());
        }
        List<SetmealDish> items = buildItems(dto.getDishes());
        BigDecimal original = originalPrice(items);
        ensurePriceSane(dto.getPrice(), original);

        setmeal.setName(dto.getName().trim());
        setmeal.setCategoryId(dto.getCategoryId());
        setmeal.setPrice(MoneyUtils.normalize(dto.getPrice()));
        setmeal.setImage(trimToNull(dto.getImage()));
        setmeal.setDescription(trimToNull(dto.getDescription()));
        if (dto.getStatus() != null) {
            setmeal.setStatus(dto.getStatus() == 0 ? 0 : 1);
        }
        setmealMapper.updateById(setmeal);

        // 内含菜品全量替换（DTO 里 @NotEmpty，所以这里一定是完整的一份）
        replaceItems(id, items);
        log.info("编辑套餐 id={} name={} items={}", id, setmeal.getName(), items.size());
        evictMenu();
        return detail(id);
    }

    /** 上下架：单独一个动作，避免编辑时误把停售的套餐重新放出去。 */
    @Transactional
    public ShopSetmealVO setStatus(Long id, Integer status) {
        if (status == null || (status != 0 && status != 1)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "状态只能是 0 停售或 1 起售");
        }
        Setmeal setmeal = require(id);
        setmeal.setStatus(status);
        setmealMapper.updateById(setmeal);
        log.info("套餐 {} → {}", id, status == 1 ? "起售" : "停售");
        evictMenu();
        return detail(id);
    }

    /** 删除（逻辑删除）：有在途订单直接拒；删完顺手清购物车。 */
    @Transactional
    public void delete(Long id) {
        Setmeal setmeal = require(id);
        Integer active = toIntMap(dishStatsMapper.setmealActiveOrderCounts(), "activeOrders", "setmealId").get(id);
        if (active != null && active > 0) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "「" + setmeal.getName() + "」还有 " + active + " 笔进行中的订单，先处理完再删；只想先停卖可以改成停售");
        }
        setmealMapper.deleteById(id);
        setmealDishMapper.delete(new LambdaQueryWrapper<SetmealDish>().eq(SetmealDish::getSetmealId, id));
        int cleared = shoppingCartMapper.delete(
                new LambdaQueryWrapper<ShoppingCart>().eq(ShoppingCart::getSetmealId, id));
        log.info("删除套餐 id={} name={}，清理购物车 {} 行", id, setmeal.getName(), cleared);
        evictMenu();
    }

    // ---------------- 内部 ----------------

    private Setmeal require(Long id) {
        Setmeal setmeal = id == null ? null : setmealMapper.selectById(id);
        if (setmeal == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "套餐不存在或已删除");
        }
        return setmeal;
    }

    /** 套餐只能挂在 type=2 的分类下：分类类型搞反，菜单页就串味了。 */
    private void requireCategory(Long categoryId) {
        Category category = categoryId == null ? null : categoryMapper.selectById(categoryId);
        if (category == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "分类不存在，请刷新后重选");
        }
        if (category.getType() == null || category.getType() != CATEGORY_TYPE_SETMEAL) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "「" + category.getName() + "」是菜品分类，套餐请选套餐分类");
        }
    }

    /**
     * 把入参转成待入库的关系行，同时做三件事：菜品必须存在、不许重复、名称与单价落快照。
     *
     * <p>快照是关键：套餐内容定下来之后，菜品调价不该悄悄改变「这个套餐原本值多少钱」。
     */
    private List<SetmealDish> buildItems(List<SetmealDishDTO> dtos) {
        if (dtos == null || dtos.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "套餐至少要包含一道菜");
        }
        Set<Long> seen = new LinkedHashSet<>();
        List<SetmealDish> items = new ArrayList<>(dtos.size());
        for (SetmealDishDTO dto : dtos) {
            if (dto.getDishId() == null) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "菜品 id 不能为空");
            }
            if (!seen.add(dto.getDishId())) {
                // 同一道菜勾两次是操作手滑，不是"要两份"——要两份请改份数
                throw new BusinessException(ErrorCode.PARAM_ERROR,
                        "同一道菜不能重复加进套餐，要两份请改份数");
            }
            Dish dish = dishMapper.selectById(dto.getDishId());
            if (dish == null) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "菜品不存在或已删除，请刷新后重选");
            }
            int copies = dto.getCopies() == null ? 1 : dto.getCopies();
            if (copies < 1 || copies > 99) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "份数只能是 1–99");
            }
            SetmealDish item = new SetmealDish();
            item.setDishId(dish.getId());
            item.setName(dish.getName());
            item.setPrice(MoneyUtils.normalize(dish.getPrice()));
            item.setCopies(copies);
            items.add(item);
        }
        return items;
    }

    /** 单品合计 = Σ(单价快照 × 份数)。 */
    private BigDecimal originalPrice(List<SetmealDish> items) {
        BigDecimal total = MoneyUtils.zero();
        for (SetmealDish item : items) {
            total = MoneyUtils.add(total, MoneyUtils.multiply(item.getPrice(), item.getCopies()));
        }
        return total;
    }

    /**
     * 套餐价必须 &gt; 0 且 ≤ 单品合计。
     *
     * <p>上限不是"限制商家让利"，是拦住标错的价：套餐比单点贵，顾客点开一算就知道被宰，
     * 而商家往往是在抽屉里把 32 填成了 320。
     */
    private void ensurePriceSane(BigDecimal price, BigDecimal originalPrice) {
        BigDecimal normalized = MoneyUtils.normalize(price);
        if (normalized.compareTo(MoneyUtils.zero()) <= 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "套餐价必须大于 0");
        }
        if (normalized.compareTo(originalPrice) > 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "套餐价 ¥" + MoneyUtils.format(normalized)
                            + " 高于内含菜品合计 ¥" + MoneyUtils.format(originalPrice)
                            + "，套餐应该比单点便宜");
        }
    }

    private void replaceItems(Long setmealId, List<SetmealDish> items) {
        setmealDishMapper.delete(
                new LambdaQueryWrapper<SetmealDish>().eq(SetmealDish::getSetmealId, setmealId));
        if (items == null || items.isEmpty()) {
            return;
        }
        for (SetmealDish item : items) {
            SetmealDish row = new SetmealDish();
            row.setSetmealId(setmealId);
            row.setDishId(item.getDishId());
            row.setName(item.getName());
            row.setPrice(item.getPrice());
            row.setCopies(item.getCopies());
            setmealDishMapper.insert(row);
        }
    }

    /** 一次查完所有套餐的内含明细，按 setmealId 分组（避免每个套餐查一次）。 */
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

    /** 明细里出现的菜品 id → 当前菜品（用于补图片与「是否还起售」）。 */
    private Map<Long, Dish> dishMap(Map<Long, List<SetmealDish>> itemsBySetmeal) {
        Set<Long> dishIds = new LinkedHashSet<>();
        for (List<SetmealDish> items : itemsBySetmeal.values()) {
            for (SetmealDish item : items) {
                dishIds.add(item.getDishId());
            }
        }
        if (dishIds.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, Dish> map = new LinkedHashMap<>();
        for (Dish dish : dishMapper.selectBatchIds(dishIds)) {
            map.put(dish.getId(), dish);
        }
        return map;
    }

    private Map<Long, String> categoryNames() {
        Map<Long, String> map = new LinkedHashMap<>();
        for (Category category : categoryMapper.selectList(null)) {
            map.put(category.getId(), category.getName());
        }
        return map;
    }

    private Map<Long, Integer> toIntMap(List<Map<String, Object>> rows, String valueKey, String idKey) {
        Map<Long, Integer> map = new LinkedHashMap<>();
        if (rows == null) {
            return map;
        }
        for (Map<String, Object> row : rows) {
            Object id = row.get(idKey);
            Object value = row.get(valueKey);
            if (id instanceof Number && value instanceof Number) {
                map.put(((Number) id).longValue(), ((Number) value).intValue());
            }
        }
        return map;
    }

    private ShopSetmealVO toVO(Setmeal setmeal, Map<Long, String> categoryNames, List<SetmealDish> items,
                              Map<Long, Dish> dishes, int soldCount, int activeOrders) {
        ShopSetmealVO vo = new ShopSetmealVO();
        vo.setId(setmeal.getId());
        vo.setName(setmeal.getName());
        vo.setCategoryId(setmeal.getCategoryId());
        vo.setCategoryName(categoryNames.get(setmeal.getCategoryId()));
        vo.setPrice(setmeal.getPrice());
        vo.setImage(setmeal.getImage());
        vo.setDescription(setmeal.getDescription());
        vo.setStatus(setmeal.getStatus());
        vo.setSoldCount(soldCount);
        vo.setActiveOrders(activeOrders);

        List<ShopSetmealVO.Item> itemVOs = new ArrayList<>(items.size());
        BigDecimal original = MoneyUtils.zero();
        int totalCopies = 0;
        for (SetmealDish item : items) {
            ShopSetmealVO.Item itemVO = new ShopSetmealVO.Item();
            itemVO.setDishId(item.getDishId());
            itemVO.setName(item.getName());
            itemVO.setPrice(item.getPrice());
            itemVO.setCopies(item.getCopies());
            Dish dish = dishes.get(item.getDishId());
            itemVO.setImage(dish == null ? null : dish.getImage());
            // 菜被删或停售：套餐里那一条要变灰，商家得知道这个套餐现在卖不完整
            itemVO.setDishAvailable(dish != null && dish.getStatus() != null && dish.getStatus() == 1);
            itemVOs.add(itemVO);

            original = MoneyUtils.add(original, MoneyUtils.multiply(item.getPrice(), item.getCopies()));
            totalCopies += item.getCopies();
        }
        vo.setDishes(itemVOs);
        vo.setDishKinds(items.size());
        vo.setTotalCopies(totalCopies);
        vo.setOriginalPrice(original);
        vo.setDiscount(MoneyUtils.subtract(original, setmeal.getPrice()));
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
