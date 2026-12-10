package com.yunshan.delivery.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 某订单的配送轨迹：起点（门店）→ 途中上报点 → 终点（收货地址）。
 *
 * <p><b>为什么起终点要单独拎出来，而不是塞进 points 数组的第一位和最后一位</b>：
 * <ul>
 *   <li><b>语义不同</b>：起点是门店、终点是收货地址，它们不是骑手上报的位置，
 *       没有时间也没有速度。混在 points 里，前端画图时要靠 index 特判，
 *       第一次做的人一定会把「门店」画成「骑手到过这里」；</li>
 *   <li><b>可能是估算值</b>：收货地址表里没有经纬度（只有省市区+详细地址），
 *       终点坐标只能由门店坐标做偏移估算。前端必须知道这是估算值，
 *       否则用户会拿它跟地图 App 比对然后投诉。用 {@code endApproximate} 明说。</li>
 * </ul>
 *
 * <p>{@code points} 可以是空数组：刚派单还没上报过位置时，
 * 页面上应该显示「骑手尚未上报位置」，而不是报错或画一条假线。
 */
@Data
public class DeliveryTrackVO {

    private Long orderId;
    private String orderNumber;

    private Long riderId;
    private String riderName;

    /** 起点：门店坐标（取店铺配置的定位，固定值）。 */
    private Point start;

    /** 终点：收货地址的大致位置。 */
    private Point end;

    /**
     * 终点是否只是估算。
     *
     * <p>收货地址没有经纬度列，本模块用门店坐标加固定偏移推导一个点，
     * 仅用于把轨迹画完整。真实项目这里应当接入地理编码服务
     * （地址 → 经纬度），当前是课程设计环境，不引第三方依赖，故为 true。
     */
    private Boolean endApproximate;

    /** 途中上报点，按上报顺序正序。 */
    private List<Point> points;

    /** 上报点数量，前端据此判断「有没有轨迹可画」。 */
    private Integer pointCount;

    /**
     * 轨迹总长（km）：把相邻点用 Haversine 累加。
     *
     * <p>这是「骑手实际跑了多远」，与任务上的 {@code distanceKm}（起终点直线距离）
     * 不是一回事：绕路、回退都会让它更长。两个数都在，正好能看出配送是否绕远。
     */
    private BigDecimal pathLengthKm;

    /** 一个坐标点。时间是空表示这是起终点（不是上报点）。 */
    @Data
    public static class Point {
        private BigDecimal latitude;
        private BigDecimal longitude;
        private LocalDateTime reportTime;
        private BigDecimal speed;

        public Point() {
        }

        public Point(BigDecimal latitude, BigDecimal longitude, LocalDateTime reportTime,
                     BigDecimal speed) {
            this.latitude = latitude;
            this.longitude = longitude;
            this.reportTime = reportTime;
            this.speed = speed;
        }
    }
}
