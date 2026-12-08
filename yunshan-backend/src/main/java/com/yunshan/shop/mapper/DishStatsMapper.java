package com.yunshan.shop.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

/**
 * 菜品维度的经营数据（商家端用，不属于顾客侧读模型）。
 *
 * <p>两个口径差别很关键：
 * <ul>
 *   <li><b>销量</b>只统计已支付及之后（2/3/4/5），待付款与已取消不算——否则退掉的单也算业绩；</li>
 *   <li><b>在途单</b>统计 1/2/3/4，用来拦住「菜还在锅里就被删掉」。</li>
 * </ul>
 */
@Mapper
public interface DishStatsMapper {

    @Select("SELECT d.dish_id AS dishId, SUM(d.number) AS soldCount "
            + "FROM order_detail d JOIN orders o ON o.id = d.order_id "
            + "WHERE o.status IN (2, 3, 4, 5) AND d.dish_id IS NOT NULL "
            + "GROUP BY d.dish_id")
    List<Map<String, Object>> soldCounts();

    @Select("SELECT d.dish_id AS dishId, COUNT(DISTINCT o.id) AS activeOrders "
            + "FROM order_detail d JOIN orders o ON o.id = d.order_id "
            + "WHERE o.status IN (1, 2, 3, 4) AND d.dish_id IS NOT NULL "
            + "GROUP BY d.dish_id")
    List<Map<String, Object>> activeOrderCounts();

    /**
     * 套餐销量：与菜品同口径（只算 2/3/4/5）。
     * <p>单独一条 SQL 而不是和菜品合并：两者的 id 空间不同，合并了 service 侧还要拆回来。
     */
    @Select("SELECT d.setmeal_id AS setmealId, SUM(d.number) AS soldCount "
            + "FROM order_detail d JOIN orders o ON o.id = d.order_id "
            + "WHERE o.status IN (2, 3, 4, 5) AND d.setmeal_id IS NOT NULL "
            + "GROUP BY d.setmeal_id")
    List<Map<String, Object>> setmealSoldCounts();

    /**
     * 套餐在途单数：<b>删除保护的口径</b>。
     * <p>少了这一条，「套餐还在厨房里就被删掉」这件事完全没有拦截——
     * 菜品的同名查询有，套餐的以前没有，因为那时候没有套餐这门生意。
     */
    @Select("SELECT d.setmeal_id AS setmealId, COUNT(DISTINCT o.id) AS activeOrders "
            + "FROM order_detail d JOIN orders o ON o.id = d.order_id "
            + "WHERE o.status IN (1, 2, 3, 4) AND d.setmeal_id IS NOT NULL "
            + "GROUP BY d.setmeal_id")
    List<Map<String, Object>> setmealActiveOrderCounts();
}
