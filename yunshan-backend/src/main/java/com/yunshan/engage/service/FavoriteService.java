package com.yunshan.engage.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.engage.entity.UserFavorite;
import com.yunshan.engage.mapper.UserFavoriteMapper;
import com.yunshan.engage.vo.FavoriteVO;
import com.yunshan.shop.entity.Dish;
import com.yunshan.shop.entity.Setmeal;
import com.yunshan.shop.mapper.DishMapper;
import com.yunshan.shop.mapper.SetmealMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 收藏：菜品/套餐的收藏与取消。
 *
 * <p><b>幂等靠唯一索引，不靠先查后插</b>（铁律三）：
 * 收藏动作是「插一行，撞 {@code uk_fav} 就当成功」，取消是「删，删 0 行也算成功」。
 * 两条都是幂等的，所以 {@link #toggle} 可以放心地基于它们组合 ——
 * 前端快速双击「收藏」不会插出两行，也不会因为并发把状态搞成「时收藏时不收藏」以外的东西。
 *
 * <p><b>目标是真是假在这里不校验</b>：收藏一个不存在的 id 最坏结果是一条指向空气的
 * 脏记录，展示时会被标成「已下架」；而为了它去查两次库（dish + setmeal）会让
 * 「收藏」这个高频动作变慢。取舍是「允许脏收藏，展示时兜住」。
 * 注意这是<b>收藏</b>的取舍，预约单正相反 —— 那里一定要校验，因为预约是承诺。
 */
@Service
public class FavoriteService {

    private static final Logger log = LoggerFactory.getLogger(FavoriteService.class);

    /** 目标已被物理删除时的占位名，避免前端显示空白格子。 */
    private static final String GONE_NAME = "已下架商品";

    private final UserFavoriteMapper userFavoriteMapper;
    private final DishMapper dishMapper;
    private final SetmealMapper setmealMapper;

    public FavoriteService(UserFavoriteMapper userFavoriteMapper, DishMapper dishMapper,
                           SetmealMapper setmealMapper) {
        this.userFavoriteMapper = userFavoriteMapper;
        this.dishMapper = dishMapper;
        this.setmealMapper = setmealMapper;
    }

    /**
     * 收藏。
     *
     * <p>重复收藏<b>不报错也不重复插</b>：撞唯一索引就吞掉。
     * 为什么吞：收藏是幂等动词，用户点两次「收藏」和点一次应当得到同一个结果（已收藏）。
     * 报「已收藏过」只会让前端多写一个分支。
     *
     * @return true 表示新增了一条；false 表示本来就收藏过（幂等命中）
     */
    public boolean add(Long userId, Integer type, Long id) {
        assertType(type);
        UserFavorite favorite = new UserFavorite();
        favorite.setUserId(userId);
        favorite.setTargetType(type);
        favorite.setTargetId(id);
        try {
            return userFavoriteMapper.insert(favorite) == 1;
        } catch (DuplicateKeyException e) {
            // uk_fav 冲突 = 已经收藏过。这是幂等命中，不是错误
            log.debug("重复收藏 userId={} type={} id={}，按幂等处理", userId, type, id);
            return false;
        }
    }

    /**
     * 取消收藏。
     *
     * <p>删 0 行也算成功（本来就没收藏），理由同 {@link #add}：
     * 目标是「取消之后就是未收藏」，无论之前是什么状态都该达到这个结果。
     */
    public boolean remove(Long userId, Integer type, Long id) {
        assertType(type);
        int deleted = userFavoriteMapper.delete(new LambdaQueryWrapper<UserFavorite>()
                .eq(UserFavorite::getUserId, userId)
                .eq(UserFavorite::getTargetType, type)
                .eq(UserFavorite::getTargetId, id));
        return deleted > 0;
    }

    /**
     * 切换收藏状态。
     *
     * <p>实现是「先查当前状态，再执行相反动作」，而不是「insert 撞了就删」——
     * 后者的语义在并发下会变成「两个人同时点，结果两人都变成未收藏」，
     * 而这里的语义是「最终状态 = 最后一次点击的相反状态」，可接受且好解释。
     *
     * @return 切换之后是否收藏（true = 现在是收藏状态）
     */
    public boolean toggle(Long userId, Integer type, Long id) {
        assertType(type);
        if (isFavorited(userId, type, id)) {
            remove(userId, type, id);
            return false;
        }
        add(userId, type, id);
        return true;
    }

    /** 是否已收藏。详情页进页面就调一次，走 (user_id, target_type, target_id) 唯一索引等值查。 */
    public boolean isFavorited(Long userId, Integer type, Long id) {
        assertType(type);
        Long count = userFavoriteMapper.selectCount(new LambdaQueryWrapper<UserFavorite>()
                .eq(UserFavorite::getUserId, userId)
                .eq(UserFavorite::getTargetType, type)
                .eq(UserFavorite::getTargetId, id));
        return count != null && count > 0;
    }

    /**
     * 我的收藏，按收藏时间倒序。
     *
     * <p>名称/图片/价格<b>实时 join</b> 菜品表与套餐表（不存快照）：
     * 菜品改价后收藏列表必须显示新价，否则顾客按旧价下单会以为被坑。
     *
     * <p>目标已下架或已删除的项<b>照样返回</b>，只是 {@code onSale=false}。
     * 悄悄过滤掉会让顾客以为收藏丢了 —— 那比看到一个灰掉的条目更糟。
     *
     * <p>批量查询而不是 N+1：先用一次 selectList 拿到全部收藏记录，
     * 再把 id 分组成两个集合各查一次 dish / setmeal。100 条收藏只有 3 次查询。
     */
    public List<FavoriteVO> listMine(Long userId) {
        List<UserFavorite> favorites = userFavoriteMapper.selectList(
                new LambdaQueryWrapper<UserFavorite>()
                        .eq(UserFavorite::getUserId, userId)
                        .orderByDesc(UserFavorite::getCreateTime)
                        .orderByDesc(UserFavorite::getId));
        if (favorites.isEmpty()) {
            return Collections.emptyList();
        }

        Set<Long> dishIds = new LinkedHashSet<>();
        Set<Long> setmealIds = new LinkedHashSet<>();
        for (UserFavorite favorite : favorites) {
            if (favorite.getTargetType() != null && favorite.getTargetType() == UserFavorite.TYPE_DISH) {
                dishIds.add(favorite.getTargetId());
            } else if (favorite.getTargetType() != null
                    && favorite.getTargetType() == UserFavorite.TYPE_SETMEAL) {
                setmealIds.add(favorite.getTargetId());
            }
        }

        java.util.Map<Long, Dish> dishes = loadDishes(dishIds);
        java.util.Map<Long, Setmeal> setmeals = loadSetmeals(setmealIds);

        List<FavoriteVO> result = new ArrayList<>(favorites.size());
        for (UserFavorite favorite : favorites) {
            result.add(toVO(favorite, dishes, setmeals));
        }
        return result;
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    private FavoriteVO toVO(UserFavorite favorite, java.util.Map<Long, Dish> dishes,
                            java.util.Map<Long, Setmeal> setmeals) {
        FavoriteVO vo = new FavoriteVO();
        vo.setId(favorite.getId());
        vo.setTargetType(favorite.getTargetType());
        vo.setTargetId(favorite.getTargetId());
        vo.setCreateTime(favorite.getCreateTime());

        if (favorite.getTargetType() != null && favorite.getTargetType() == UserFavorite.TYPE_DISH) {
            fillFromDish(vo, dishes.get(favorite.getTargetId()));
        } else if (favorite.getTargetType() != null
                && favorite.getTargetType() == UserFavorite.TYPE_SETMEAL) {
            fillFromSetmeal(vo, setmeals.get(favorite.getTargetId()));
        } else {
            // 脏数据（类型不在 1/2 内）：照样返回，让前端能显示并让用户手动取消
            vo.setName(GONE_NAME);
            vo.setOnSale(false);
        }
        return vo;
    }

    private void fillFromDish(FavoriteVO vo, Dish dish) {
        if (dish == null) {
            vo.setName(GONE_NAME);
            vo.setOnSale(false);
            return;
        }
        vo.setName(dish.getName());
        vo.setImage(dish.getImage());
        vo.setPrice(dish.getPrice());
        vo.setOnSale(dish.getStatus() != null && dish.getStatus() == 1);
    }

    private void fillFromSetmeal(FavoriteVO vo, Setmeal setmeal) {
        if (setmeal == null) {
            vo.setName(GONE_NAME);
            vo.setOnSale(false);
            return;
        }
        vo.setName(setmeal.getName());
        vo.setImage(setmeal.getImage());
        vo.setPrice(setmeal.getPrice());
        vo.setOnSale(setmeal.getStatus() != null && setmeal.getStatus() == 1);
    }

    /**
     * 批量取菜品。
     *
     * <p>注意 {@code Dish} 上有 {@code @TableLogic}，MyBatis-Plus 会自动加
     * {@code deleted = 0}，所以逻辑删除的菜查不到 —— 那正是我们要的（标成已下架）。
     */
    private java.util.Map<Long, Dish> loadDishes(Set<Long> ids) {
        if (ids.isEmpty()) {
            return Collections.emptyMap();
        }
        List<Dish> list = dishMapper.selectBatchIds(ids);
        java.util.Map<Long, Dish> map = new java.util.HashMap<>();
        for (Dish dish : list) {
            map.put(dish.getId(), dish);
        }
        return map;
    }

    private java.util.Map<Long, Setmeal> loadSetmeals(Set<Long> ids) {
        if (ids.isEmpty()) {
            return Collections.emptyMap();
        }
        List<Setmeal> list = setmealMapper.selectBatchIds(ids);
        java.util.Map<Long, Setmeal> map = new java.util.HashMap<>();
        for (Setmeal setmeal : list) {
            map.put(setmeal.getId(), setmeal);
        }
        return map;
    }

    /**
     * 类型白名单校验。
     *
     * <p>DTO 上已有 {@code @Min(1) @Max(2)}，这里再校验一次是因为
     * Service 也可能被定时任务或测试直接调用，不能只靠 Controller 的注解。
     */
    private void assertType(Integer type) {
        if (type == null || (type != UserFavorite.TYPE_DISH && type != UserFavorite.TYPE_SETMEAL)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "收藏类型只能是 1（菜品）或 2（套餐）");
        }
    }
}
