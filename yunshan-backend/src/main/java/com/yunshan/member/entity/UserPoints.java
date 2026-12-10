package com.yunshan.member.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 顾客积分账户（一人一行，{@code uk_points_user} 保证）。
 *
 * <p><b>为什么把 balance 和 total_earned 分成两个字段</b>：
 * <ul>
 *   <li>{@code balance} 是<b>可用余额</b>，能花、能抵钱，会减少；</li>
 *   <li>{@code total_earned} 是<b>累计获得</b>，只增不减，专门用来判定等级。</li>
 * </ul>
 * 如果只留一个字段，用户花掉积分就会掉级 —— 那是「花钱受罚」，
 * 体验上完全反直觉，业务上也解释不通（会员等级衡量的是历史贡献，不是当前存款）。
 * 所以退款、兑换、后台扣减都只动 {@code balance}，永不动 {@code total_earned}。
 *
 * <p>字段与 {@code db/schema-extension.sql} 第 20 张表一一对应，不加冗余列。
 */
@Data
@TableName("user_points")
public class UserPoints {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    /** 当前可用积分余额，不会为负（由原子 UPDATE 的 WHERE 条件兜底）。 */
    private Integer balance;

    /** 累计获得积分：升级依据，只增不减。 */
    private Integer totalEarned;

    /** 会员等级 1-5，等级名与折扣见 member_level_rule。 */
    private Integer level;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
