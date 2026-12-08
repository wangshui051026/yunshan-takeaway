package com.yunshan.user.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yunshan.common.cache.CacheAsideReader;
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
import com.yunshan.user.vo.MenuSnapshot;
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

    /** 菜单缓存键。顾客端所有用户看到的是同一份菜单，所以不带 userId。 */
    public static final String MENU_CACHE_KEY = "yunshan:menu:all";

    /**
     * 菜单缓存 60 秒。
     *
     * <p>为什么是 60 秒而不是更长：商家改完菜品要「立刻」在顾客菜单上看到，
     * 演示时改一道菜停售再刷新小程序，不能等 10 分钟。60 秒是「省掉绝大多数
     * 重复查询」和「改动能及时生效」之间的折中 —— 而且商家侧的写操作会主动
     * 失效这个键（见 {@link #evictMenuCache()}），TTL 只是兜底。
     */
    private static final java.time.Duration MENU_TTL = java.time.Duration.ofSeconds(60);

    private final CategoryMapper categoryMapper;
    private final DishMapper dishMapper;
    private final ReviewService reviewService;
    private final FlavorService flavorService;
    private final SetmealQueryService setmealQueryService;
    private final CacheAsideReader cacheAsideReader;

    public DishQueryService(CategoryMapper categoryMapper, DishMapper dishMapper,
                            ReviewService reviewService, FlavorService flavorService,
                            SetmealQueryService setmealQueryService,
                            CacheAsideReader cacheAsideReader) {
        this.categoryMapper = categoryMapper;
        this.dishMapper = dishMapper;
        this.reviewService = reviewService;
        this.flavorService = flavorService;
        this.setmealQueryService = setmealQueryService;
        this.cacheAsideReader = cacheAsideReader;
    }

    /**
     * 菜单（带 60 秒缓存）。
     *
     * <p>原来每次请求都做「查分类 + 查菜品 + 评分聚合 + 口味分组 + 查套餐」五件事，
     * 21 道菜时无感，菜品上百就会明显拖慢首屏。菜单是典型的读多写少、且所有用户
     * 看到同一份的数据，最适合做缓存。
     *
     * <p>返回类型是 List，Jackson 反序列化需要具体类型，所以用一个包装类承载
     * （直接 {@code List<MenuCategoryVO>.class} 在运行时拿不到泛型）。实际取用时
     * 用 TypeReference 也能做，但包装类对调试更友好，缓存里存的内容一眼能看懂。
     */
    public java.util.List<MenuCategoryVO> menu() {
        MenuSnapshot snapshot = cacheAsideReader.get(
                MENU_CACHE_KEY, MENU_TTL, MenuSnapshot.class, this::buildMenuSnapshot);
        return snapshot == null ? java.util.Collections.emptyList() : snapshot.getCategories();
    }

    /** 商家改完菜品/套餐后调用，让顾客下次进菜单立刻看到新数据。 */
    public void evictMenuCache() {
        cacheAsideReader.evict(MENU_CACHE_KEY);
    }

    private MenuSnapshot buildMenuSnapshot() {
        return new MenuSnapshot(buildMenu());
    }

    /** 真正干活的方法：查分类 + 查菜品 + 评分聚合 + 口味分组 + 查套餐。 */
    private List<MenuCategoryVO> buildMenu() {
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
