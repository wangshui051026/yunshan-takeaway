package com.yunshan.marketing.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 顾客券展示（我的券 / 可用券列表）。
 *
 * <p><b>为什么状态既要 code 又要文案</b>：code 给前端做逻辑（决定按钮行为），
 * 文案给人看。分开之后前端不需要维护一份「1 → 未使用」的映射表，
 * 而这份映射表恰恰是最容易跟后端不同步的东西。
 *
 * <p>{@link #expireText} 单独给出「还剩 3 天到期」这种人话：
 * 券的紧迫感是促销的核心，只给一个 {@code 2026-12-01 00:00:00} 时间戳，
 * 顾客要点开详情才知道快到期了。
 */
@Data
public class CouponVO {

    private Long id;
    private Long templateId;
    private String name;

    /** 冗余出来的券面主文案，如「满 50 减 10」。 */
    private String faceText;

    private Integer type;
    private String typeText;
    private BigDecimal threshold;
    private BigDecimal discount;
    private BigDecimal discountRate;

    /** 折扣券封顶金额，其他类型为 null。 */
    private BigDecimal maxDiscount;

    /** 1 未使用 2 已使用 3 已过期。 */
    private Integer status;
    private String statusText;

    /** 是否此刻可用（未使用 + 未过期 + 在适用范围内）。 */
    private Boolean usable;

    /**
     * 这笔单上能抵多少钱；不在结算场景（我的券页）时为 0.00。
     * <p>它由 {@code CouponService.calcDiscount} 算出来，前端只负责显示，
     * <b>不许用券面额代替</b>——折扣券的券面额是不存在的，满减券也可能被封顶削掉。
     */
    private BigDecimal discountAmount;

    /** 不可用原因，如「2026-12-01 已过期」。可用时为 null。 */
    private String unusableReason;

    private LocalDateTime expireTime;

    /** 「还剩 3 天到期」/「今天 24:00 到期」/「已过期」之类的口语化描述。 */
    private String expireText;

    private LocalDateTime useTime;
    private Long orderId;

    /** 1 全店 2 指定分类 3 指定菜品。 */
    private Integer scope;

    /** 适用范围文案，如「全店通用」「仅限分类：热菜、主食」。 */
    private String scopeText;

    private LocalDateTime createTime;
}
