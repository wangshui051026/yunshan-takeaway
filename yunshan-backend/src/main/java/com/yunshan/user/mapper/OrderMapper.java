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
     * 用户订单的游标分页（手写 SQL）。
     *
     * <p><b>为什么不用 LambdaQueryWrapper 拼</b>：`orders.order_time` 是秒精度的 datetime，
     * 而「游标比较」需要 {@code (order_time < T) OR (order_time = T AND id < I)} 这样的
     * 嵌套括号。用 wrapper 的 {@code and(w -> w.lt(..).or(..))} 时括号层级容易出问题 ——
     * 实测在 CI 上出现同秒记录重复/漏读，本地因为数据时间戳恰好不同而偶发通过。
     * 手写 SQL 把括号写死，一眼能看懂，也便于加 EXPLAIN 验证走索引。
     *
     * <p>索引建议：{@code (user_id, order_time, id)} 覆盖这个查询的过滤与排序。
     *
     * @param cursorTime 上一页最后一条的 order_time（秒精度）；为 null 表示第一页
     * @param cursorId   上一页最后一条的 id；与 cursorTime 配对
     */
    @Select("<script>"
            + "SELECT * FROM orders WHERE user_id = #{userId} "
            + "<if test='statuses != null and statuses.size() > 0'>"
            + "AND status IN "
            + "<foreach collection='statuses' item='s' open='(' separator=',' close=')'>#{s}</foreach> "
            + "</if>"
            + "<if test='cursorTime != null'>"
            + "AND (order_time &lt; #{cursorTime} OR (order_time = #{cursorTime} AND id &lt; #{cursorId})) "
            + "</if>"
            + "ORDER BY order_time DESC, id DESC LIMIT #{limit}"
            + "</script>")
    List<Order> selectByCursor(@Param("userId") Long userId,
                               @Param("statuses") java.util.Collection<Integer> statuses,
                               @Param("cursorTime") java.sql.Timestamp cursorTime,
                               @Param("cursorId") Long cursorId,
                               @Param("limit") int limit);

    /**
     * 商家订单的游标分页（条件与用户端一致，只是不带 user_id 过滤）。
     *
     * <p>索引建议：{@code (status, order_time, id)}。
     */
    @Select("<script>"
            + "SELECT * FROM orders WHERE 1 = 1 "
            + "<if test='statuses != null and statuses.size() > 0'>"
            + "AND status IN "
            + "<foreach collection='statuses' item='s' open='(' separator=',' close=')'>#{s}</foreach> "
            + "</if>"
            + "<if test='cursorTime != null'>"
            + "AND (order_time &lt; #{cursorTime} OR (order_time = #{cursorTime} AND id &lt; #{cursorId})) "
            + "</if>"
            + "ORDER BY order_time DESC, id DESC LIMIT #{limit}"
            + "</script>")
    List<Order> selectByCursorForShop(@Param("statuses") java.util.Collection<Integer> statuses,
                                      @Param("cursorTime") java.sql.Timestamp cursorTime,
                                      @Param("cursorId") Long cursorId,
                                      @Param("limit") int limit);
}
