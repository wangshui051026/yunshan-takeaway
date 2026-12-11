package com.yunshan.delivery.dto;

import lombok.Data;

import javax.validation.constraints.DecimalMax;
import javax.validation.constraints.DecimalMin;
import javax.validation.constraints.NotNull;
import java.math.BigDecimal;

/**
 * 位置上报入参：骑手 App 每隔几十秒推一个点上来。
 *
 * <p><b>为什么要做范围校验（纬度 ±90、经度 ±180）</b>：
 * 手机定位在隧道、地下车库、室内会给出 (0,0) 或离谱的坐标。
 * 这些脏点一旦入库，轨迹图会突然画到几内亚湾（(0,0) 就在那儿），
 * 距离统计也会瞬间算成上万公里。校验放在入口，脏数据就进不了库。
 *
 * <p><b>为什么用 BigDecimal 而不是 double</b>：数据库列是 {@code DECIMAL(10,7)}。
 * 用 double 接收会在「值刚好在边界」（89.99999999）时因为二进制表示误差
 * 变成 90.00000000000001，校验边界和落库精度对不上；
 * BigDecimal 是十进制精确表示，边界判断与列定义一致。
 *
 * <p>{@code orderId} 可空：骑手刚上线还没派单时也要上报位置（地图上看到他待命在哪）。
 * 这类点 order_id 为 NULL，按订单查轨迹时自然被排除。
 */
@Data
public class LocationReportDTO {

    @NotNull(message = "骑手 id 不能为空")
    private Long riderId;

    /** 关联订单；待命状态下允许为空。 */
    private Long orderId;

    /** 纬度 -90 ~ 90（南纬为负）。 */
    @NotNull(message = "纬度不能为空")
    @DecimalMin(value = "-90", message = "纬度范围是 -90 ~ 90，请检查定位是否正常")
    @DecimalMax(value = "90", message = "纬度范围是 -90 ~ 90，请检查定位是否正常")
    private BigDecimal latitude;

    /** 经度 -180 ~ 180（西经为负）。 */
    @NotNull(message = "经度不能为空")
    @DecimalMin(value = "-180", message = "经度范围是 -180 ~ 180，请检查定位是否正常")
    @DecimalMax(value = "180", message = "经度范围是 -180 ~ 180，请检查定位是否正常")
    private BigDecimal longitude;

    /**
     * 速度 km/h，可空。
     *
     * <p>不设下限校验：设备在静止时可能报负数（传感器噪声），
     * 落库前由 Service 归零处理。这里只挡「明显不可能」的上限 200 km/h ——
     * 电动车再快也到不了，超过就是 GPS 跳点。
     */
    @DecimalMax(value = "200", message = "速度看起来不正常（超过 200 km/h），请检查定位")
    private BigDecimal speed;
}
