package com.yunshan.engage.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 站内消息：订单状态变更、领券成功、系统公告等推给顾客的文字通知。
 *
 * <p>为什么不用 WebSocket 直推就够了：顾客可能不在线，消息要能落地补看。
 * WebSocket 是「即时感」，这张表是「不丢」，两者互补。
 *
 * <p>消息只增不改语义（除 read_flag），所以没有软删除列：
 * 顾客删除消息走物理删（{@code delete from notification where user_id=? and id=?}），
 * 删掉的通知没有对账价值，留着只会让表无限膨胀。
 *
 * <p>{@code readFlag} 是 0/1 而不是布尔：MySQL 的 TINYINT 映射到 Java 用 Integer
 * 最省事，与项目其余状态列一致。
 */
@Data
@TableName("notification")
public class Notification {

    /** 1 订单消息。 */
    public static final int TYPE_ORDER = 1;
    /** 2 优惠券消息。 */
    public static final int TYPE_COUPON = 2;
    /** 3 系统公告。 */
    public static final int TYPE_SYSTEM = 3;
    /** 4 积分消息。 */
    public static final int TYPE_POINTS = 4;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    /** 1 订单 2 优惠券 3 系统 4 积分。 */
    private Integer type;

    private String title;

    private String content;

    /** 关联业务 id（订单 id / 券 id）；纯公告为 null。 */
    private Long relatedId;

    /** 0 未读 1 已读。 */
    private Integer readFlag;

    private LocalDateTime createTime;
}
