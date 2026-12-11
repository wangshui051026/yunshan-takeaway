package com.yunshan.member.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yunshan.member.entity.UserPointsLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 积分流水读写。
 *
 * <p>本接口没有「查询某订单有没有发过积分」的方法 —— 那是刻意的。
 * 幂等的唯一入口是 {@code insert} 撞 {@code uk_points_order_type}，
 * 一旦有人在 Service 里先调查询再插，就重新引入了「两个请求都查到没有」的并发窗口。
 * 要判重就读唯一约束的报错，不要读表。
 */
@Mapper
public interface UserPointsLogMapper extends BaseMapper<UserPointsLog> {

    /** 回填补齐 balance_after：插入时还不知道变动后余额，写完后统一回填。 */
    @Update("UPDATE user_points_log SET balance_after = #{balanceAfter} WHERE id = #{id}")
    int fillBalanceAfter(@Param("id") Long id, @Param("balanceAfter") int balanceAfter);

    /** 最近 N 条流水（游标分页在账户流水的量级上没有必要，limit 足够）。 */
    @Select("SELECT * FROM user_points_log WHERE user_id = #{userId} ORDER BY id DESC LIMIT #{limit}")
    List<UserPointsLog> selectRecent(@Param("userId") Long userId, @Param("limit") int limit);

    /** 某订单某类型的流水（退款时要看原本发了多少，这是「事后核对」不是「事前判重」）。 */
    @Select("SELECT * FROM user_points_log WHERE order_id = #{orderId} AND type = #{type}")
    UserPointsLog selectByOrderAndType(@Param("orderId") Long orderId, @Param("type") int type);

    /** 后台统计：某类型积分累计绝对值（发放总量 / 消耗总量）。 */
    @Select("SELECT IFNULL(SUM(ABS(change_amount)), 0) FROM user_points_log WHERE type = #{type}")
    long sumAbsByType(@Param("type") int type);

    /** 后台统计：今天某类型的累计绝对值。 */
    @Select("SELECT IFNULL(SUM(ABS(change_amount)), 0) FROM user_points_log "
            + "WHERE type = #{type} AND create_time >= CURDATE()")
    long sumAbsByTypeToday(@Param("type") int type);
}
