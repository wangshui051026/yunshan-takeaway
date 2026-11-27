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
}
