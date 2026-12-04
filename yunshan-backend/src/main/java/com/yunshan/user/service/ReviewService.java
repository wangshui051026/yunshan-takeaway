package com.yunshan.user.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yunshan.common.constant.OrderStatus;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.shop.entity.Dish;
import com.yunshan.shop.entity.DishReview;
import com.yunshan.shop.mapper.DishMapper;
import com.yunshan.shop.mapper.DishReviewMapper;
import com.yunshan.user.dto.DishRatingDTO;
import com.yunshan.user.dto.OrderReviewDTO;
import com.yunshan.user.dto.ReviewItemDTO;
import com.yunshan.user.entity.Order;
import com.yunshan.user.entity.OrderDetail;
import com.yunshan.user.entity.User;
import com.yunshan.user.mapper.OrderDetailMapper;
import com.yunshan.user.mapper.OrderMapper;
import com.yunshan.user.mapper.UserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 菜品评价：菜单要评分汇总，详情页要评论列表，订单完成后要能写评（W5）。
 *
 * <p>写评的四条闸，任何一条不过都不落库：
 * <ol>
 *   <li>订单必须是本人的；</li>
 *   <li>订单必须<b>已完成</b>（status=5）—— 没吃到就评是刷分；</li>
 *   <li>只能给该单明细里真实存在的菜打分；</li>
 *   <li>同一单同一道菜只能评一次（先查 + 唯一索引兜底）。</li>
 * </ol>
 */
@Service
public class ReviewService {

    private static final Logger log = LoggerFactory.getLogger(ReviewService.class);

    private static final int LIST_LIMIT = 30;
    private static final int CONTENT_MAX = 255;
    /** 没填内容时的默认文案：dish_review.content 是 NOT NULL，空串会让列表出现空白行。 */
    private static final String DEFAULT_CONTENT = "该用户没有填写评价内容";

    private final DishReviewMapper dishReviewMapper;
    private final DishMapper dishMapper;
    private final OrderMapper orderMapper;
    private final OrderDetailMapper orderDetailMapper;
    private final UserMapper userMapper;

    public ReviewService(DishReviewMapper dishReviewMapper, DishMapper dishMapper,
                         OrderMapper orderMapper, OrderDetailMapper orderDetailMapper,
                         UserMapper userMapper) {
        this.dishReviewMapper = dishReviewMapper;
        this.dishMapper = dishMapper;
        this.orderMapper = orderMapper;
        this.orderDetailMapper = orderDetailMapper;
        this.userMapper = userMapper;
    }

    /** 所有菜品的评分汇总，key = dishId；菜单页一次查完，避免 N+1。 */
    public Map<Long, DishRatingDTO> ratingMap() {
        List<DishRatingDTO> rows = dishReviewMapper.selectRatingSummary();
        Map<Long, DishRatingDTO> map = new LinkedHashMap<>();
        for (DishRatingDTO row : rows) {
            map.put(row.getDishId(), row);
        }
        return map;
    }

    public Map<String, Object> detail(Long dishId) {
        Dish dish = dishMapper.selectById(dishId);
        if (dish == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "菜品不存在");
        }
        List<DishReview> list = dishReviewMapper.selectList(
                new LambdaQueryWrapper<DishReview>()
                        .eq(DishReview::getDishId, dishId)
                        .orderByDesc(DishReview::getCreateTime)
                        .last("LIMIT " + LIST_LIMIT));

        int count = list.size();
        BigDecimal sum = BigDecimal.ZERO;
        int[] distribution = new int[6];
        for (DishReview review : list) {
            int rating = review.getRating() == null ? 5 : review.getRating();
            sum = sum.add(BigDecimal.valueOf(rating));
            if (rating >= 1 && rating <= 5) {
                distribution[rating]++;
            }
        }
        BigDecimal average = count == 0
                ? null
                : sum.divide(BigDecimal.valueOf(count), 1, BigDecimal.ROUND_HALF_UP);

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("dishId", dishId);
        summary.put("dishName", dish.getName());
        summary.put("rating", average);
        summary.put("reviewCount", count);
        summary.put("distribution", distribution);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("summary", summary);
        result.put("list", count == 0 ? Collections.emptyList() : list);
        return result;
    }

    /**
     * 写评价：一次提交整单，逐菜打分。
     *
     * @return 实际写入的条数（重复提交已评过的菜会被单独挑出来报错，不静默吞掉）
     */
    @Transactional
    public int write(Long userId, Long orderId, OrderReviewDTO dto) {
        Order order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "订单不存在");
        }
        if (!order.getUserId().equals(userId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权评价他人订单");
        }
        if (order.getStatus() == null || order.getStatus() != OrderStatus.COMPLETED) {
            // 未完成/已取消/已退款都不能评：没吃到的单打 5 星是纯刷分
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "订单当前状态为「" + OrderStatus.nameOf(order.getStatus()) + "」，完成后才能评价");
        }

        List<OrderDetail> details = orderDetailMapper.selectList(
                new LambdaQueryWrapper<OrderDetail>().eq(OrderDetail::getOrderId, orderId));
        Set<Long> orderedDishIds = new LinkedHashSet<>();
        for (OrderDetail detail : details) {
            // 套餐行（dish_id 为空）不参与评价：套餐没有独立评分口径，
            // 要给套餐里的菜打分，请按单品下单后再评。
            if (detail.getDishId() != null) {
                orderedDishIds.add(detail.getDishId());
            }
        }
        if (orderedDishIds.isEmpty()) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "这一单全是套餐，套餐不支持评价；想给里面的菜打分可以按单品下单后再评");
        }

        Set<Long> alreadyReviewed = new HashSet<>(dishReviewMapper.selectReviewedDishIds(orderId));

        // 先全部校验完再写：不要写了一半才发现第三道菜不属于这单
        Set<Long> seen = new HashSet<>();
        for (ReviewItemDTO item : dto.getItems()) {
            if (item.getDishId() == null) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "菜品 id 不能为空");
            }
            if (!seen.add(item.getDishId())) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "同一道菜重复提交了，请检查");
            }
            if (!orderedDishIds.contains(item.getDishId())) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "只能评价这一单里有的菜");
            }
            if (alreadyReviewed.contains(item.getDishId())) {
                Dish dish = dishMapper.selectById(item.getDishId());
                String name = dish == null ? ("id=" + item.getDishId()) : dish.getName();
                throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                        "「" + name + "」这一单已经评过了，不能重复评价");
            }
            if (item.getRating() == null || item.getRating() < 1 || item.getRating() > 5) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "评分只能是 1–5 星");
            }
        }

        // 昵称取当前快照：用户改昵称后，历史评价仍读得出「当时是谁」，与 operation_log 同思路
        String nickname = nicknameOf(userId);
        int written = 0;
        for (ReviewItemDTO item : dto.getItems()) {
            DishReview review = new DishReview();
            review.setOrderId(orderId);
            review.setDishId(item.getDishId());
            review.setUserId(userId);
            review.setNickname(nickname);
            review.setRating(item.getRating());
            review.setContent(normalizeContent(item.getContent()));
            review.setCreateTime(LocalDateTime.now());
            try {
                dishReviewMapper.insert(review);
                written++;
            } catch (DuplicateKeyException e) {
                // 并发/重放：唯一索引兜底，整笔回滚，前端提示「已评过」
                throw new BusinessException(ErrorCode.BUSINESS_ERROR, "这一单已经评价过了，不能重复提交");
            }
        }
        log.info("订单评价写入 orderId={} userId={} 条数={}", orderId, userId, written);
        return written;
    }

    /** 某订单里已评价的菜品 id（订单详情用它决定「去评价」按钮显不显示）。 */
    public List<Long> reviewedDishIds(Long orderId) {
        if (orderId == null) {
            return Collections.emptyList();
        }
        return new ArrayList<>(dishReviewMapper.selectReviewedDishIds(orderId));
    }

    private String nicknameOf(Long userId) {
        User user = userId == null ? null : userMapper.selectById(userId);
        if (user == null || user.getNickname() == null || user.getNickname().trim().isEmpty()) {
            return "匿名顾客";
        }
        return user.getNickname().trim();
    }

    /** content 是 NOT NULL：空白统一落到一句默认话，别在列表里留白行。 */
    private String normalizeContent(String content) {
        if (content == null) {
            return DEFAULT_CONTENT;
        }
        String trimmed = content.trim();
        if (trimmed.isEmpty()) {
            return DEFAULT_CONTENT;
        }
        return trimmed.length() > CONTENT_MAX ? trimmed.substring(0, CONTENT_MAX) : trimmed;
    }
}
