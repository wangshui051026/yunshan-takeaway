package com.yunshan.delivery.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 配送任务：一张订单对应一个配送任务，一对一（{@code uk_delivery_order}）。
 *
 * <p><b>为什么不把骑手字段直接加到 orders 表上</b>：
 * <ol>
 *   <li>订单是「顾客视角」的凭证，配送是「运力视角」的工单，两者的生命周期不同
 *       （配送可以取消重派，订单状态不该跟着来回跳）；</li>
 *   <li>{@code orders} 已经有 7 个时间戳字段，再塞派单/取货/送达三个会变成
 *       「一张表什么都装」；</li>
 *   <li>订单模块已经稳定且有 122 例测试守着，加列要动实体和一堆 mapper，
 *       风险远大于新建一张表。</li>
 * </ol>
 *
 * <p><b>状态机（单向，只允许下列转移）</b>：
 * <pre>
 *   1 待派 ──派单──▶ 2 已派 ──取货──▶ 3 已取货 ──送达──▶ 4 已送达（终态）
 *     │                │
 *     └──────取消──────┴──▶ 5 已取消（终态）
 * </pre>
 * 与订单状态一一对应：2 已派 ↔ 订单 3 已接单，3 已取货 ↔ 订单 4 派送中。
 *
 * <p><b>所有转移都走 CAS</b>（{@code UPDATE ... WHERE id=? AND status=期望态}）。
 * 尤其是「派单」：两个管理员同时点自动派单，只有一个能改成功，
 * 另一个拿到 0 行受影响就会放弃，不会出现「一单派给两个人」。
 *
 * <p>{@code assignTime} 是平均配送时长的起点，{@code arriveTime} 是终点，
 * 所以派单和送达两处必须写准 —— 漏写一个，统计报表就少一行数据。
 */
@Data
@TableName("delivery_task")
public class DeliveryTask {

    /** 1 待派：已支付但还没分给骑手。 */
    public static final int STATUS_PENDING = 1;
    /** 2 已派：已指定骑手，骑手还没到店取货。 */
    public static final int STATUS_ASSIGNED = 2;
    /** 3 已取货：骑手拿到餐，路上。 */
    public static final int STATUS_PICKED = 3;
    /** 4 已送达：终态。 */
    public static final int STATUS_ARRIVED = 4;
    /** 5 已取消：终态，订单侧同步退款或取消。 */
    public static final int STATUS_CANCELLED = 5;

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 订单 id，全表唯一（一单只有一个配送任务）。 */
    private Long orderId;

    /** 骑手 id；null 表示还没派出去。 */
    private Long riderId;

    /** 1 待派 2 已派 3 已取货 4 已送达 5 已取消。 */
    private Integer status;

    private LocalDateTime assignTime;
    private LocalDateTime pickupTime;
    private LocalDateTime arriveTime;

    /** 配送距离（km），派单时由起终点坐标算出并落库，避免每次列表都重算。 */
    private BigDecimal distanceKm;

    private String remark;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    /** 状态文案，唯一口径。 */
    public static String nameOf(Integer status) {
        if (status == null) {
            return "未知状态(空)";
        }
        switch (status) {
            case STATUS_PENDING:
                return "待派单";
            case STATUS_ASSIGNED:
                return "已派单";
            case STATUS_PICKED:
                return "已取货";
            case STATUS_ARRIVED:
                return "已送达";
            case STATUS_CANCELLED:
                return "已取消";
            default:
                return "未知状态(" + status + ")";
        }
    }

    /** 是否还在进行中（1/2/3）：只有这几个状态占用骑手运力。 */
    public static boolean isActive(Integer status) {
        return status != null && (status == STATUS_PENDING || status == STATUS_ASSIGNED
                || status == STATUS_PICKED);
    }
}
