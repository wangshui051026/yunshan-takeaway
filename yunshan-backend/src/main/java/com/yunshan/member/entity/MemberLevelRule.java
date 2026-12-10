package com.yunshan.member.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 会员等级规则（一行一档，{@code uk_level} 保证档位唯一）。
 *
 * <p><b>为什么等级不硬编码在代码里</b>：运营随时会调「白银要多少分」「黄金打几折」，
 * 硬编码意味着每调一次参数就要改代码、重新发版、重新跑测试。
 * 放进表里，后台改一行就生效（配合 {@code MemberLevelScheduler} 凌晨重算等级，
 * 已经升级的用户不会因为门槛变高而被静默降级到看不见的地方）。
 *
 * <p><b>为什么 discount_rate 用 0.95 表示 95 折</b>：和 {@code coupon_template}
 * 的折扣率口径保持一致。整个项目只有一种折扣表达方式，前端不用记两套换算。
 *
 * <p>本表只有 5 行、走 {@code uk_level} 索引，所以不做缓存 —— 缓存的收益远小于
 * 「后台改完规则前端还看旧值」带来的困惑。
 */
@Data
@TableName("member_level_rule")
public class MemberLevelRule {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 等级 1-5，数字越大越高。 */
    private Integer level;

    /** 等级名，如「青铜」。 */
    private String name;

    /** 升到本档所需累计积分（闭区间左端：totalEarned >= minPoints 即达标）。 */
    private Integer minPoints;

    /** 积分倍率：1.00 表示 1 元 1 分，1.50 表示 1 元 1.5 分。 */
    private BigDecimal pointsRate;

    /** 会员折扣：0.95 表示 95 折（付款时乘这个系数）。 */
    private BigDecimal discountRate;

    /** 等级图标（emoji 或图片路径），可空。 */
    private String icon;

    /** 权益说明，可空。 */
    private String benefits;
}
