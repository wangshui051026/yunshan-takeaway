package com.yunshan.admin.mapper;

import com.yunshan.admin.vo.AdminOverviewVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;
import java.util.List;

/**
 * 后台统计查询（只读）。
 *
 * <p>全部走注解 SQL、无用户输入拼接；金额用 DECIMAL 原样返回，不在 SQL 里做浮点运算。
 */
@Mapper
public interface AdminStatsMapper {

    /** 今日订单数。 */
    @Select("SELECT COUNT(*) FROM `orders` WHERE DATE(`order_time`) = CURDATE()")
    long countTodayOrders();

    /** 今日成交额：只统计已支付及之后的状态，待付款/已取消不计。 */
    @Select("SELECT IFNULL(SUM(`amount`), 0) FROM `orders` "
            + "WHERE DATE(`order_time`) = CURDATE() AND `status` IN (2, 3, 4, 5)")
    BigDecimal sumTodayPaidAmount();

    /** 待接单笔数（商家待办）。 */
    @Select("SELECT COUNT(*) FROM `orders` WHERE `status` = 2")
    long countWaitingAccept();

    /** 今日新增顾客。 */
    @Select("SELECT COUNT(*) FROM `user` WHERE DATE(`create_time`) = CURDATE()")
    long countTodayNewUsers();

    /** 累计订单数。 */
    @Select("SELECT COUNT(*) FROM `orders`")
    long countTotalOrders();

    /** 累计成交额。 */
    @Select("SELECT IFNULL(SUM(`amount`), 0) FROM `orders` WHERE `status` IN (2, 3, 4, 5)")
    BigDecimal sumTotalPaidAmount();

    /** 全量状态分布。 */
    @Select("SELECT `status` AS status, COUNT(*) AS count FROM `orders` GROUP BY `status`")
    List<AdminOverviewVO.StatusSlice> statusDistribution();

    /**
     * 近 N 天趋势：缺口由 Service 补零，SQL 只返回有单的日期。
     */
    @Select("SELECT DATE_FORMAT(`order_time`, '%Y-%m-%d') AS date, "
            + "COUNT(*) AS orderCount, "
            + "IFNULL(SUM(CASE WHEN `status` IN (2, 3, 4, 5) THEN `amount` ELSE 0 END), 0) AS paidAmount "
            + "FROM `orders` "
            + "WHERE `order_time` >= DATE_SUB(CURDATE(), INTERVAL #{days} DAY) "
            + "GROUP BY DATE_FORMAT(`order_time`, '%Y-%m-%d') "
            + "ORDER BY date")
    List<AdminOverviewVO.TrendPoint> trend(@Param("days") int days);

    /**
     * 热销 Top N（按份数）。<b>只统计单品，且只按 dish_id 分组</b>。
     *
     * <p>两条都必要：
     * <ul>
     *   <li>不过滤 {@code dish_id}：套餐行（dish_id 为 NULL）会压在一堆菜上面 ——
     *       「双人套餐」卖 1 份其实代表 4 道菜，商家读这个榜会得出错误结论；</li>
     *   <li>按 {@code name} 分组：菜品改名后历史订单留着旧名，同一道菜会拆成两行
     *       （实测：红烧肉 2 份 + 旧名红烧肉 3 份，谁都不足以冲上第一）。</li>
     * </ul>
     *
     * <p>显示名取<b>当前</b>菜品名；菜品被逻辑删除时回落成订单里的历史快照名。
     */
    @Select("SELECT IFNULL(MAX(dd.name), MAX(d.name)) AS name, "
            + "SUM(d.number) AS quantity, IFNULL(SUM(d.amount), 0) AS amount "
            + "FROM `order_detail` d "
            + "LEFT JOIN `dish` dd ON dd.id = d.dish_id AND dd.deleted = 0 "
            + "WHERE d.dish_id IS NOT NULL "
            + "GROUP BY d.dish_id "
            + "ORDER BY quantity DESC "
            + "LIMIT #{limit}")
    List<AdminOverviewVO.TopDish> topDishes(@Param("limit") int limit);
}
