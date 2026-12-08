package com.yunshan.admin.mapper;

import com.yunshan.user.entity.Order;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

/**
 * 后台订单监控的跨店查询（后台看全量，商家只能看自己那一摊）。
 *
 * <p>和商家端一样手写 LIMIT：全项目只有日志与订单两处分页，
 * 为一个列表引分页插件不划算，还容易和逻辑删除的 SQL 改写打架。
 */
@Mapper
public interface AdminOrderQueryMapper {

    @Select("<script>"
            + "SELECT * FROM orders WHERE 1 = 1 "
            + "<if test='status != null'>AND status = #{status} </if>"
            + "<if test='keyword != null and keyword != \"\"'>"
            + "AND (number LIKE CONCAT('%', #{keyword}, '%') "
            + "OR consignee LIKE CONCAT('%', #{keyword}, '%') "
            + "OR phone LIKE CONCAT('%', #{keyword}, '%')) </if>"
            // 监控页按「下单时间倒序」而不是 id 倒序：id 只代表写入顺序，
            // 补录或迁移过来的历史单 id 和时间不一致，按 id 排会看起来乱序
            + "ORDER BY order_time DESC, id DESC LIMIT #{offset}, #{size}"
            + "</script>")
    List<Order> page(@Param("status") Integer status,
                     @Param("keyword") String keyword,
                     @Param("offset") int offset,
                     @Param("size") int size);

    @Select("<script>"
            + "SELECT COUNT(*) FROM orders WHERE 1 = 1 "
            + "<if test='status != null'>AND status = #{status} </if>"
            + "<if test='keyword != null and keyword != \"\"'>"
            + "AND (number LIKE CONCAT('%', #{keyword}, '%') "
            + "OR consignee LIKE CONCAT('%', #{keyword}, '%') "
            + "OR phone LIKE CONCAT('%', #{keyword}, '%')) </if>"
            + "</script>")
    long count(@Param("status") Integer status, @Param("keyword") String keyword);

    /** 7 态各多少笔：监控页顶部的分布条用它，不按当前筛选算。 */
    @Select("SELECT status, COUNT(*) AS c FROM orders GROUP BY status")
    List<Map<String, Object>> statusCounts();
}
