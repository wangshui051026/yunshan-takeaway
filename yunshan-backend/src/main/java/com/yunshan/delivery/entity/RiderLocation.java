package com.yunshan.delivery.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 骑手位置上报点（一条上报=一行）。
 *
 * <p><b>为什么用「追加流水」而不是「每单只存一个最新坐标」</b>：
 * 顾客要的不是「骑手现在在哪」，而是「骑手这一路上怎么走的」。
 * 只留最新点的话，前面走过的路全没了，轨迹页画出来只能是一条从当前位置到
 * 收货地址的直线 —— 那不是轨迹，是估算。追加写入还能顺带算出真实行驶距离。
 *
 * <p><b>表的膨胀与取舍</b>：一次配送按 30 秒上报一次、跑 30 分钟，就是 60 行。
 * 一天 200 单是 1.2 万行，一个月 36 万行，对这个课程设计的量级完全可控，
 * 所以不做清理任务；真要清就按 {@code report_time} 删老数据，索引
 * {@code idx_loc_rider_time} 正好覆盖。
 *
 * <p>{@code orderId} 允许为空：骑手刚上线还没派单时也上报位置（用于地图上
 * 看到他待命在哪）。这类点在「按订单查轨迹」时自然被 order_id 索引过滤掉，
 * 不会污染配送轨迹。
 *
 * <p>经纬度用 {@code DECIMAL(10,7)}：7 位小数约 1 厘米精度，远超外卖定位需要；
 * 用定点而不是 DOUBLE 是为了让「同一个点」在任何机器上比较结果一致（浮点会漂）。
 */
@Data
@TableName("rider_location")
public class RiderLocation {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long riderId;

    /** 关联订单；待命状态上报时为 null。 */
    private Long orderId;

    /** 纬度 -90 ~ 90。 */
    private BigDecimal latitude;

    /** 经度 -180 ~ 180。 */
    private BigDecimal longitude;

    /** 速度 km/h，可为空（部分设备拿不到）。 */
    private BigDecimal speed;

    private LocalDateTime reportTime;
}
