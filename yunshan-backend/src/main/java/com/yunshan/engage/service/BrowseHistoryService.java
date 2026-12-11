package com.yunshan.engage.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.engage.entity.UserBrowseHistory;
import com.yunshan.engage.mapper.UserBrowseHistoryMapper;
import com.yunshan.engage.vo.BrowseHistoryVO;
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
 * 浏览历史：记录顾客看过哪些菜品/套餐，供「最近浏览」入口使用。
 *
 * <p><b>同一目标只留一条</b>，靠 {@code uk_browse(user_id, target_type, target_id)} 保证。
 * 落地写法是三步：
 * <ol>
 *   <li>{@code UPDATE ... SET view_time = NOW()} —— 命中就把时间刷到最新（1 行）；</li>
 *   <li>没命中（0 行）说明这条还没有，去 INSERT；</li>
 *   <li>INSERT 撞唯一键说明「刚才有人替我插了」（同一用户并发点两次，或多端同时在线），
 *       catch 掉再 UPDATE 一次即可。</li>
 * </ol>
 *
 * <p><b>为什么不用「insert ... on duplicate key update」</b>：
 * MyBatis-Plus 的 insert 是静态 SQL，绕不进去；手写 upsert 要把所有列名重复一遍，
 * 而这张表将来加字段时容易漏。三步写法慢一点点，但每一步都直白可读、易改。
 * 关键在于<b>不能只 catch 不 update</b> —— 那样时间刷不新，「最近浏览」顺序就乱了。
 */
@Service
public class BrowseHistoryService {

    private static final Logger log = LoggerFactory.getLogger(BrowseHistoryService.class);

    /** 「最近浏览」默认返回条数：够铺满一屏，再多也没人往下翻。 */
    private static final int DEFAULT_LIMIT = 20;
    /** 单次最多返回条数，挡住 {@code ?limit=100000} 这类请求。 */
    private static final int MAX_LIMIT = 100;
    /** 目标已被物理删除时的占位名。 */
    private static final String GONE_NAME = "已下架商品";

    private final UserBrowseHistoryMapper browseHistoryMapper;
    private final DishMapper dishMapper;
    private final SetmealMapper setmealMapper;

    public BrowseHistoryService(UserBrowseHistoryMapper browseHistoryMapper, DishMapper dishMapper,
                                SetmealMapper setmealMapper) {
        this.browseHistoryMapper = browseHistoryMapper;
        this.dishMapper = dishMapper;
        this.setmealMapper = setmealMapper;
    }

    /**
     * 记录一次浏览。
     *
     * <p>返回 void 而不是记录 id：这是埋点类调用，前端不关心结果，
     * 也不需要靠它做后续操作。任何异常都往上报（不吞），
     * 但「目标不存在」这种情况仍然会记录 —— 顾客确实看过那个页面，
     * 只是商品卖完了，历史里留着「已下架」比丢掉更符合直觉。
     */
    public void record(Long userId, Integer type, Long id) {
        assertType(type);

        // 第一次尝试：把已存在记录的时间刷成现在
        if (browseHistoryMapper.touchViewTime(userId, type, id) > 0) {
            return;
        }

        // 没有这条记录 → 首次浏览，插一条
        UserBrowseHistory history = new UserBrowseHistory();
        history.setUserId(userId);
        history.setTargetType(type);
        history.setTargetId(id);
        try {
            browseHistoryMapper.insert(history);
        } catch (DuplicateKeyException e) {
            // 并发：别人刚插进去了。再刷一次时间，保证「最近浏览」顺序正确。
            // 这里如果直接 return，用户会看到这个商品排在上一次浏览的位置，
            // 而不是刚刚浏览的位置 —— 一个看起来随机、实际是并发窗口导致的小 bug。
            browseHistoryMapper.touchViewTime(userId, type, id);
            log.debug("并发重复上报浏览 userId={} type={} id={}，已刷新时间", userId, type, id);
        }
    }

    /**
     * 最近浏览，按浏览时间倒序。
     *
     * @param limit 条数；不传或非法时用 {@link #DEFAULT_LIMIT}，超过上限按上限截断
     */
    public List<BrowseHistoryVO> listMine(Long userId, int limit) {
        int size = normalizeLimit(limit);
        List<UserBrowseHistory> list = browseHistoryMapper.selectList(
                new LambdaQueryWrapper<UserBrowseHistory>()
                        .eq(UserBrowseHistory::getUserId, userId)
                        .orderByDesc(UserBrowseHistory::getViewTime)
                        .orderByDesc(UserBrowseHistory::getId)
                        .last("LIMIT " + size));
        if (list.isEmpty()) {
            return Collections.emptyList();
        }

        Set<Long> dishIds = new LinkedHashSet<>();
        Set<Long> setmealIds = new LinkedHashSet<>();
        for (UserBrowseHistory history : list) {
            if (history.getTargetType() != null
                    && history.getTargetType() == UserBrowseHistory.TYPE_DISH) {
                dishIds.add(history.getTargetId());
            } else if (history.getTargetType() != null
                    && history.getTargetType() == UserBrowseHistory.TYPE_SETMEAL) {
                setmealIds.add(history.getTargetId());
            }
        }

        java.util.Map<Long, Dish> dishes = loadDishes(dishIds);
        java.util.Map<Long, Setmeal> setmeals = loadSetmeals(setmealIds);

        List<BrowseHistoryVO> result = new ArrayList<>(list.size());
        for (UserBrowseHistory history : list) {
            result.add(toVO(history, dishes, setmeals));
        }
        return result;
    }

    /**
     * 清空全部浏览历史。
     *
     * <p>物理删而不是标记：这张表的每一行都只是「顾客看过什么」的缓存性质数据，
     * 没有对账价值，留着只会无限膨胀。删除条件带 user_id，越权保护在 SQL 里。
     *
     * @return 实际删除的条数（前端可以用于提示「已清空 N 条」）
     */
    public int clear(Long userId) {
        return browseHistoryMapper.delete(new LambdaQueryWrapper<UserBrowseHistory>()
                .eq(UserBrowseHistory::getUserId, userId));
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    private BrowseHistoryVO toVO(UserBrowseHistory history, java.util.Map<Long, Dish> dishes,
                                 java.util.Map<Long, Setmeal> setmeals) {
        BrowseHistoryVO vo = new BrowseHistoryVO();
        vo.setId(history.getId());
        vo.setTargetType(history.getTargetType());
        vo.setTargetId(history.getTargetId());
        vo.setViewTime(history.getViewTime());

        if (history.getTargetType() != null
                && history.getTargetType() == UserBrowseHistory.TYPE_DISH) {
            Dish dish = dishes.get(history.getTargetId());
            if (dish != null) {
                vo.setName(dish.getName());
                vo.setImage(dish.getImage());
                vo.setPrice(dish.getPrice());
            } else {
                vo.setName(GONE_NAME);
            }
        } else if (history.getTargetType() != null
                && history.getTargetType() == UserBrowseHistory.TYPE_SETMEAL) {
            Setmeal setmeal = setmeals.get(history.getTargetId());
            if (setmeal != null) {
                vo.setName(setmeal.getName());
                vo.setImage(setmeal.getImage());
                vo.setPrice(setmeal.getPrice());
            } else {
                vo.setName(GONE_NAME);
            }
        } else {
            vo.setName(GONE_NAME);
        }
        return vo;
    }

    private java.util.Map<Long, Dish> loadDishes(Set<Long> ids) {
        if (ids.isEmpty()) {
            return Collections.emptyMap();
        }
        java.util.Map<Long, Dish> map = new java.util.HashMap<>();
        for (Dish dish : dishMapper.selectBatchIds(ids)) {
            map.put(dish.getId(), dish);
        }
        return map;
    }

    private java.util.Map<Long, Setmeal> loadSetmeals(Set<Long> ids) {
        if (ids.isEmpty()) {
            return Collections.emptyMap();
        }
        java.util.Map<Long, Setmeal> map = new java.util.HashMap<>();
        for (Setmeal setmeal : setmealMapper.selectBatchIds(ids)) {
            map.put(setmeal.getId(), setmeal);
        }
        return map;
    }

    /**
     * 规整条数。
     *
     * <p>非法值（≤0、超大）一律映射到安全范围而不是报错：
     * 「最近浏览」是展示型接口，为参数不合法中断整个列表不划算。
     */
    private int normalizeLimit(int limit) {
        if (limit <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(limit, MAX_LIMIT);
    }

    private void assertType(Integer type) {
        if (type == null
                || (type != UserBrowseHistory.TYPE_DISH && type != UserBrowseHistory.TYPE_SETMEAL)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "浏览类型只能是 1（菜品）或 2（套餐）");
        }
    }
}
