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

    @Select("SELECT d.dish_id AS dishId, d.name AS name, SUM(d.number) AS quantity, "
            + "SUM(d.amount) AS amount "
            + "FROM order_detail d JOIN orders o ON o.id = d.order_id "
            + "WHERE o.status IN (2, 3, 4, 5) "
            + "GROUP BY d.dish_id, d.name ORDER BY quantity DESC LIMIT #{limit}")
    List<Map<String, Object>> topDishes(@Param("limit") int limit);

    @Select("SELECT c.name AS name, SUM(d.number) AS quantity "
            + "FROM order_detail d JOIN orders o ON o.id = d.order_id "
            + "JOIN dish dd ON dd.id = d.dish_id JOIN category c ON c.id = dd.category_id "
            + "WHERE o.status IN (2, 3, 4, 5) AND d.dish_id IS NOT NULL "
            + "GROUP BY c.id, c.name ORDER BY quantity DESC")
    List<Map<String, Object>> categoryShare();
}
