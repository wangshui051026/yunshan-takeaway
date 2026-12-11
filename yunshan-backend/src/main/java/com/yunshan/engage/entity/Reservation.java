package com.yunshan.engage.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 预约单：顾客把「什么时候来取餐」提前定下来，商家按预约时段备餐。
 *
 * <p>为什么单独开一张表而不是复用 {@code orders}：预约单在「确认」之前
 * 不占库存、不走支付、不进商家接单队列，和订单的生命周期完全不同；
 * 硬塞进 orders 会让那边的 7 态机多出几个只有预约才走的边。
 *
 * <p>状态只有 4 态，且与订单状态码<b>刻意错开语义</b>：
 * <pre>
 *   1 待确认 —— 顾客刚提交，商家还没看
 *   2 已确认 —— 商家承诺了这个时段，可以做餐了
 *   3 已完成 —— 顾客取餐完毕（终态）
 *   4 已取消 —— 顾客或商家取消（终态）
 * </pre>
 * 没有「待付款」：预约不预收钱，取餐时现场结算，所以金额只是<b>预估</b>。
 *
 * <p>{@code itemsJson} 存下单那一刻的菜品快照（名字/单价/数量）。
 * 菜品改名或调价后，历史预约单上的内容必须还是当时看到的那个，
 * 所以不做关联查询，直接冻一份 JSON。
 */
@Data
@TableName("reservation")
public class Reservation {

    /** 1 待确认。 */
    public static final int STATUS_PENDING = 1;
    /** 2 已确认。 */
    public static final int STATUS_CONFIRMED = 2;
    /** 3 已完成（终态）。 */
    public static final int STATUS_COMPLETED = 3;
    /** 4 已取消（终态）。 */
    public static final int STATUS_CANCELLED = 4;

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 预约单号：YY + yyyyMMdd + 4 位随机，唯一性靠 uk_reservation_no 兜底。 */
    private String reservationNo;

    private Long userId;

    /** 取餐人。 */
    private String consignee;

    private String phone;

    private LocalDate reserveDate;

    /** 时段字符串，如 {@code 12:00}；取值域由业务常量约束，不是自由文本。 */
    private String reserveTime;

    /** 1 到店自取 2 配送。 */
    private Integer pickupType;

    /** 预估金额：按快照单价 × 数量算出来的，取餐时以实际结算为准。 */
    private BigDecimal amount;

    private Integer status;

    private String remark;

    /** 菜品明细 JSON 快照，见 {@code itemsJson} 的写入方 ReservationService。 */
    private String itemsJson;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
