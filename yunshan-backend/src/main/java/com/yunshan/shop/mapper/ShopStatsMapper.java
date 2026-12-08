package com.yunshan.shop.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

/**
 * 商家端经营统计的取数 SQL。
 *
 * <p>口径统一：**只有 2/3/4/5（已付款）算营业额**，待付款和已取消/已退款一律不算
 * —— 否则退掉的单会被算成业绩，商家对账时永远对不上。
 */
@Mapper
public interface ShopStatsMapper {

    @Select("SELECT COUNT(*) AS orderCount, IFNULL(SUM(amount), 0) AS amount, "
            + "IFNULL(AVG(amount), 0) AS avgTicket "
            + "FROM orders WHERE DATE(order_time) = CURDATE() AND status IN (2, 3, 4, 5)")
    Map<String, Object> today();

    @Select("SELECT COUNT(*) AS orderCount, IFNULL(SUM(amount), 0) AS amount "
            + "FROM orders WHERE status IN (2, 3, 4, 5)")
    Map<String, Object> total();

    @Select("SELECT COUNT(*) AS pending FROM orders WHERE status = 2")
    Integer pendingCount();

    /** 近 N 天每日营业额；缺的日期由 service 补零。 */
    @Select("SELECT DATE(order_time) AS day, COUNT(*) AS orderCount, IFNULL(SUM(amount), 0) AS amount "
            + "FROM orders WHERE status IN (2, 3, 4, 5) "
            + "AND order_time >= DATE_SUB(CURDATE(), INTERVAL #{days} DAY) "
            + "GROUP BY DATE(order_time) ORDER BY day")
    List<Map<String, Object>> dailyTrend(@Param("days") int days);

    /**
     * 菜品排行：<b>只排单品</b>（{@code dish_id IS NOT NULL}），<b>且只按 dish_id 分组</b>。
     *
     * <p>两条过滤都是踩出来的：
     * <ol>
     *   <li><b>不过滤 dish_id</b>：套餐行（dish_id 为 NULL）会以「单人工作餐」这样的名字混进菜品榜。
     *       菜品和套餐是两种颗粒度，混排之后「米饭卖了 3 份」和「双人套餐卖了 2 份」会挨在一起。</li>
     *   <li><b>按 dish_id + name 分组</b>：菜品改名后，历史订单留着旧名（快照是刻意的），
     *       于是同一道菜会拆成「红烧肉 2 份」+「旧名红烧肉 3 份」两行。排行榜上出现两道菜，
     *       而且谁都不足以冲到第一 —— 这是实测出来的，不是理论担忧。</li>
     * </ol>
     *
     * <p>显示名取<b>当前</b>菜品名（LEFT JOIN dish），这样改过名的菜在榜上只有一个正确名字。
     * 菜品被删（逻辑删除）时 currentName 为空，回落成订单里的历史快照名。
     */
    @Select("SELECT d.dish_id AS dishId, "
            + "IFNULL(MAX(dd.name), MAX(d.name)) AS name, "
            + "SUM(d.number) AS quantity, SUM(d.amount) AS amount "
            + "FROM order_detail d JOIN orders o ON o.id = d.order_id "
            + "LEFT JOIN dish dd ON dd.id = d.dish_id AND dd.deleted = 0 "
            + "WHERE o.status IN (2, 3, 4, 5) AND d.dish_id IS NOT NULL "
            + "GROUP BY d.dish_id ORDER BY quantity DESC LIMIT #{limit}")
    List<Map<String, Object>> topDishes(@Param("limit") int limit);

    /**
     * 套餐排行：与菜品榜同一套口径 —— <b>只按 setmeal_id 分组</b>，名字取当前套餐名。
     * 单独一栏，不与单品混排。
     */
    @Select("SELECT d.setmeal_id AS setmealId, "
            + "IFNULL(MAX(dd.name), MAX(d.name)) AS name, "
            + "SUM(d.number) AS quantity, SUM(d.amount) AS amount "
            + "FROM order_detail d JOIN orders o ON o.id = d.order_id "
            + "LEFT JOIN setmeal dd ON dd.id = d.setmeal_id AND dd.deleted = 0 "
            + "WHERE o.status IN (2, 3, 4, 5) AND d.setmeal_id IS NOT NULL "
            + "GROUP BY d.setmeal_id ORDER BY quantity DESC LIMIT #{limit}")
    List<Map<String, Object>> setmealTop(@Param("limit") int limit);

    /**
     * 分类占比：<b>按单品口径</b>（JOIN dish 会把套餐行自然排除）。
     * <p>标题要写成「按单品分类」，不然商家会问「套餐那部分去哪了」——
     * 套餐单独有榜，占比不参与，这是刻意的。
     */
    @Select("SELECT c.name AS name, SUM(d.number) AS quantity "
            + "FROM order_detail d JOIN orders o ON o.id = d.order_id "
            + "JOIN dish dd ON dd.id = d.dish_id JOIN category c ON c.id = dd.category_id "
            + "WHERE o.status IN (2, 3, 4, 5) AND d.dish_id IS NOT NULL "
            + "GROUP BY c.id, c.name ORDER BY quantity DESC")
    List<Map<String, Object>> categoryShare();
}
