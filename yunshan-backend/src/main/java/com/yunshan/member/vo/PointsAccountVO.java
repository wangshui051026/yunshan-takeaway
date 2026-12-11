package com.yunshan.member.vo;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 积分账户总览（顾客端「我的会员」页 + 商家端会员详情的同一个结构）。
 *
 * <p><b>为什么把「还差多少分」「进度百分比」「折扣率」算好一起返回</b>：
 * 这三样前端都要用，但都不该由前端算 —— 等级门槛是可配的（运营随时改），
 * 前端硬编码 500/2000 之后，改规则那天小程序还显示旧门槛，
 * 用户就会看到一个「明明够了却不升级」的诡异界面。
 *
 * <p>折扣率与倍率都是 {@code BigDecimal}，前端展示时自己转成「95 折」文案；
 * 后端不返回中文文案，避免同一份数据在不同端写法不一致。
 */
@Data
public class PointsAccountVO {

    /** 顾客 id（商家端列表要用；顾客端用它对齐自己的身份）。 */
    private Long userId;

    /** 顾客昵称（仅商家端填充，顾客端为 null）。 */
    private String nickname;

    /** 手机号（商家端已脱敏 138****8000；顾客端不返回）。 */
    private String phone;

    /** 当前可用积分。 */
    private Integer balance;

    /** 累计获得积分（升级依据）。 */
    private Integer totalEarned;

    /** 当前等级 1-5。 */
    private Integer level;

    /** 当前等级名，如「黄金」。 */
    private String levelName;

    /** 当前等级图标。 */
    private String levelIcon;

    /** 当前等级的积分倍率，1.50 表示 1 元得 1.5 分。 */
    private BigDecimal pointsRate;

    /** 当前等级的折扣率，0.92 表示 92 折。 */
    private BigDecimal discountRate;

    /** 下一等级 id；已是最高档为 null。 */
    private Integer nextLevel;

    /** 下一等级名；已是最高档为 null。 */
    private String nextLevelName;

    /** 距离下一等级还差多少累计积分；最高档为 0。 */
    private Integer pointsToNextLevel;

    /**
     * 升级进度百分比（0-100）。
     *
     * <p>算法：以「当前档门槛 → 下一档门槛」这一段为分母，
     * 而不是「0 → 下一档门槛」。否则黄金用户看到 40% 会以为自己连白银都没到，
     * 实际他只差 300 分就铂金了。最高档固定 100。
     */
    private Integer levelProgress;

    /** 一句话权益说明，直接展示，省得前端拼字符串。 */
    private String benefitText;
}
