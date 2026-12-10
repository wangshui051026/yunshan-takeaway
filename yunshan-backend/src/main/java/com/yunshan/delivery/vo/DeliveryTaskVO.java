package com.yunshan.delivery.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 配送任务视图：商家「配送管理」列表的一行，也是后台监管看到的一行。
 *
 * <p><b>为什么把订单信息（订单号/收货人/地址）快照进这个 VO 而不是让前端再查一次订单</b>：
 * 配送列表是按任务分页的，如果每行都回查订单，20 行就是 20 次查询（N+1）。
 * 一次 JOIN 或一次批量查完再拼装，才是这个列表该有的开销。
 *
 * <p><b>时间节点全给</b>（派单/取货/送达）：配送页面最有价值的信息是「卡在哪一步」。
 * 只看状态码知道「已派单」，看时间才知道「已经派了 25 分钟还没取货」——
 * 后者才是商家要打电话催的依据。
 *
 * <p>{@code durationMinutes} 是服务端算的：前端自己减时间会遇到时区
 * （浏览器本地时区 vs 服务端 Asia/Shanghai）和 null 两个坑，
 * 算出来动辄差 8 小时，用户会以为系统坏了。
 */
@Data
public class DeliveryTaskVO {

    private Long id;
    private Long orderId;
    private String orderNumber;

    private Long riderId;
    private String riderName;
    private String riderPhone;

    /** 1 待派 2 已派 3 已取货 4 已送达 5 已取消。 */
    private Integer status;

    /** 状态文案（待派单 / 已派单 / 已取货 / 已送达 / 已取消）。 */
    private String statusText;

    private LocalDateTime assignTime;
    private LocalDateTime pickupTime;
    private LocalDateTime arriveTime;
    private LocalDateTime createTime;

    /** 配送距离（km），派单时算好落库。 */
    private BigDecimal distanceKm;

    /**
     * 已用时长（分钟）：
     * 已送达 = 派单→送达；进行中 = 派单→现在；待派 = null（还没开始计时）。
     * 前端据此显示「已送 18 分钟」/「已等 6 分钟」。
     */
    private Long durationMinutes;

    /** 收货人快照（商家要核对是不是这一单）。 */
    private String consignee;
    private String phone;
    private String address;

    private String remark;
}
