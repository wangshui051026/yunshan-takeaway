package com.yunshan.marketing.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 券模板展示（商家端列表、后台只读列表、顾客端领券中心共用）。
 *
 * <p><b>为什么要塞「已发放/总量」和「状态文案」这两个派生字段</b>：
 * 前端拿到 {@code issuedCount=97, totalCount=100} 之后要自己算「还剩 3 张」、
 * 自己判断「已抢完」，两处页面各写一遍就会不一致。文案统一在后端生成一次，
 * 三端显示同一句话。
 *
 * <p>{@link #claimable} 是「此刻能不能领」的综合结论，由 Service 计算：
 * 启用中 + 在领取时间窗内 + 未超发行量 + 未超每人限领，四条同时成立才为 true。
 * 前端只负责按它决定按钮灰不灰，不重复实现规则。
 */
@Data
public class CouponTemplateVO {

    private Long id;
    private String name;
    private Integer type;
    private String typeText;
    private BigDecimal threshold;
    private BigDecimal discount;
    private BigDecimal discountRate;
    private BigDecimal maxDiscount;
    private Integer totalCount;
    private Integer issuedCount;

    /** 「已发放 / 总量」文案，不限量时如「已发放 32 张 / 不限量」。 */
    private String issuedText;

    /** 剩余可领张数；不限量时为 null（表示无限）。 */
    private Integer remainCount;

    private Integer perUserLimit;
    private Integer validDays;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private Integer status;
    private String statusText;
    private Integer scope;
    private String scopeText;
    private String scopeIds;
    private String description;

    /** 券面主标题，如「满 50 减 10」「85 折（最多减 30）」「无门槛减 5」。 */
    private String faceText;

    /** 此刻能否领取（综合结论，前端直接用来控制按钮）。 */
    private Boolean claimable;

    /** 不能领的原因，如「已抢完，等下次发券吧」；能领时为 null。 */
    private String unclaimableReason;

    /** 我已经领了几张（仅顾客端填），商家/后台端为 null。 */
    private Integer myClaimedCount;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
