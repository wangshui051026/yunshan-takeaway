package com.yunshan.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yunshan.user.entity.Order;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 订单写入一律走条件更新（CAS）：WHERE id=? AND status=期望态。
 * 返回值 1 表示抢到了这次流转，0 表示状态已被别人改走，调用方必须按失败处理。
 */
@Mapper
public interface OrderMapper extends BaseMapper<Order> {

    /** 1 待付款 → 2 待接单（支付成功）。 */
    @Update("UPDATE orders SET status = 2, checkout_time = NOW(), pay_method = #{payMethod}, "
            + "update_time = NOW() WHERE id = #{id} AND status = 1")
    int paySuccess(@Param("id") Long id, @Param("payMethod") Integer payMethod);

    /** 1 待付款 → 6 已取消（超时任务或顾客取消）。 */
    @Update("UPDATE orders SET status = 6, cancel_time = NOW(), cancel_reason = #{reason}, "
            + "update_time = NOW() WHERE id = #{id} AND status = 1")
    int cancelUnpaid(@Param("id") Long id, @Param("reason") String reason);

    /** 2 待接单 → 3 已接单。 */
    @Update("UPDATE orders SET status = 3, update_time = NOW() WHERE id = #{id} AND status = 2")
    int accept(@Param("id") Long id);

    /** 2 待接单 → 7 已退款（商家拒单）。 */
    @Update("UPDATE orders SET status = 7, cancel_time = NOW(), cancel_reason = #{reason}, "
            + "update_time = NOW() WHERE id = #{id} AND status = 2")
    int rejectAndRefund(@Param("id") Long id, @Param("reason") String reason);

    /** 3 已接单 / 4 派送中 → 7 已退款（商家主动退款，餐已做或已在路上）。 */
    @Update("UPDATE orders SET status = 7, cancel_time = NOW(), cancel_reason = #{reason}, "
            + "update_time = NOW() WHERE id = #{id} AND status IN (3, 4)")
    int refundInProgress(@Param("id") Long id, @Param("reason") String reason);

    /** 3 已接单 → 4 派送中。 */
    @Update("UPDATE orders SET status = 4, delivery_time = NOW(), update_time = NOW() "
            + "WHERE id = #{id} AND status = 3")
    int deliver(@Param("id") Long id);

    /** 4 派送中 → 5 已完成。 */
    @Update("UPDATE orders SET status = 5, complete_time = NOW(), update_time = NOW() "
            + "WHERE id = #{id} AND status = 4")
    int complete(@Param("id") Long id);

    /** 超时（未支付）订单 id 列表，供定时任务逐单处理。 */
    @Select("SELECT id FROM orders WHERE status = 1 AND order_time < DATE_SUB(NOW(), INTERVAL #{minutes} MINUTE)")
    List<Long> selectTimeoutUnpaidIds(@Param("minutes") int minutes);

    /**
     * 用户订单的游标分页（纯 id 游标）。
     *
     * <p><b>为什么不用时间做游标</b>：`orders.order_time` 是秒精度 datetime，
     * 而 JDBC 声明了 {@code serverTimezone=Asia/Shanghai}。当 MySQL 容器本身跑在 UTC
     * （CI 上的默认行为）时，写入与读出的时区解释不一致，时间值会漂移，
     * 于是 {@code order_time = ?} 的等值比较失效 —— 实测 CI 上同秒记录必重复。
     * 本地因为 MySQL 与 JVM 同为 +08:00，漂移为零，所以这个问题只在 CI 暴露。
     *
     * <p><b>id 游标为什么对</b>：自增主键天然单调递增，且与排序方向一致
     * （新单 id 更大）。用 {@code id < cursorId} 一个条件就够，不依赖任何精度或时区。
     * 代价：如果将来改成分布式 id（雪花），单调性需要重新确认。
     *
     * @param cursorId 上一页最后一条的 id；为 null 表示第一页
     */
    @Select("<script>"
            + "SELECT * FROM orders WHERE user_id = #{userId} "
            + "<if test='statuses != null and statuses.size() > 0'>"
            + "AND status IN "
            + "<foreach collection='statuses' item='s' open='(' separator=',' close=')'>#{s}</foreach> "
            + "</if>"
            + "<if test='cursorId != null'>AND id &lt; #{cursorId} </if>"
            + "ORDER BY id DESC LIMIT #{limit}"
            + "</script>")
    List<Order> selectByCursor(@Param("userId") Long userId,
                               @Param("statuses") java.util.Collection<Integer> statuses,
                               @Param("cursorId") Long cursorId,
                               @Param("limit") int limit);

    /**
     * 商家订单的游标分页（同上，只是不带 user_id 过滤）。
     */
    @Select("<script>"
            + "SELECT * FROM orders WHERE 1 = 1 "
            + "<if test='statuses != null and statuses.size() > 0'>"
            + "AND status IN "
            + "<foreach collection='statuses' item='s' open='(' separator=',' close=')'>#{s}</foreach> "
            + "</if>"
            + "<if test='cursorId != null'>AND id &lt; #{cursorId} </if>"
            + "ORDER BY id DESC LIMIT #{limit}"
            + "</script>")
    List<Order> selectByCursorForShop(@Param("statuses") java.util.Collection<Integer> statuses,
                                      @Param("cursorId") Long cursorId,
                                      @Param("limit") int limit);
}
