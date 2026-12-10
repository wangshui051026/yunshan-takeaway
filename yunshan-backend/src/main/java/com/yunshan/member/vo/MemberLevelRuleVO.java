package com.yunshan.member.vo;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 等级规则展示（后台规则编辑页 + 顾客端「会员权益」页共用）。
 *
 * <p>比实体多两个字段：{@code discountText}（「95 折」）与 {@code rateText}
 * （「1 元 = 1.5 分」）。中文文案由后端算，因为「0.92 → 92 折」这种换算
 * 前端写一遍、后台再写一遍，两边很可能有一天算出 0.92 折。
 */
@Data
public class MemberLevelRuleVO {

    private Long id;

    private Integer level;

    private String name;

    /** 升级所需累计积分。 */
    private Integer minPoints;

    /** 积分倍率，1.50 表示 1 元得 1.5 分。 */
    private BigDecimal pointsRate;

    /** 折扣率，0.92 表示 92 折。 */
    private BigDecimal discountRate;

    private String icon;

    private String benefits;

    /** 「95 折」/「不打折」文案，优惠券与会员共用同一套换算口径。 */
    private String discountText;

    /** 「1 元 = 1.5 分」文案。 */
    private String rateText;
}
