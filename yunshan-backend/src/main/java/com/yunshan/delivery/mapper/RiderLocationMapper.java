package com.yunshan.delivery.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yunshan.delivery.entity.RiderLocation;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 骑手位置轨迹 Mapper。
 *
 * <p>只增不改不删：位置是流水，改一条历史上报点等于篡改证据。
 */
@Mapper
public interface RiderLocationMapper extends BaseMapper<RiderLocation> {

    /**
     * 某订单的最新一个上报点。
     *
     * <p>用 {@code ORDER BY id DESC LIMIT 1} 而不是 {@code ORDER BY report_time DESC}：
     * {@code report_time} 是秒精度 DATETIME，同一秒内多次上报（弱网重发、批量补报）
     * 会并列，MySQL 在并列时的返回顺序没有保证 —— 取「最新」就要有稳定的裁决依据。
     * 自增 id 与写入顺序严格一致，且不受时区影响（这个教训在订单游标那处踩过：
     * CI 上的 MySQL 跑 UTC，任何依赖时间等值的 SQL 行为都可能不同）。
     */
    @Select("SELECT * FROM rider_location WHERE order_id = #{orderId} ORDER BY id DESC LIMIT 1")
    RiderLocation selectLatestByOrder(@Param("orderId") Long orderId);

    /**
     * 某订单的全部轨迹点，按上报顺序正序。
     *
     * <p>同样按 id 排序而不是时间：轨迹要按「真实到达顺序」连成线，
     * 同一秒的两个点如果按时间排就可能连错方向，画出来的线会来回折返。
     */
    @Select("SELECT * FROM rider_location WHERE order_id = #{orderId} ORDER BY id ASC")
    List<RiderLocation> selectByOrder(@Param("orderId") Long orderId);

    /** 某骑手最近一个上报点（不区分订单），用于在地图上显示他的当前位置。 */
    @Select("SELECT * FROM rider_location WHERE rider_id = #{riderId} ORDER BY id DESC LIMIT 1")
    RiderLocation selectLatestByRider(@Param("riderId") Long riderId);
}
