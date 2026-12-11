package com.yunshan.finance.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 营收报表：一段时间的营收全貌 + 与上一等长区间的环比。
 *
 * <p><b>环比为什么必须带上同比区间的原因说明</b>：「涨了 12%」本身没有信息量——
 * 从 3 天涨到 4 天也是涨。因此本对象除了 {@code growthRate}，还带
 * {@code compareFrom / compareTo}（上一区间的实际日期）和 {@code previous*} 原始值。
 * 前端可以只显示百分比，但点开必须能看到「跟哪一段比」。
 *
 * <p><b>为什么没有「同比」（去年同期）</b>：本项目是一学期内的课程设计，
 * 上线不满一年，去年的数据必然为 0——那种同比永远是 +∞% 或者 0%，
 * 除了误导没有别的用处。等真有满一年的数据再加。
 */
@Data
public class RevenueReportVO {

    /** 统计区间（含首尾）。 */
    private LocalDate from;
    private LocalDate to;

    /** 区间内的订单总数（全部状态，衡量单量）。 */
    private Integer orderCount;

    /** 区间内支付成功笔数（客单价的分母）。 */
    private Integer paidCount;

    /** 区间内退款笔数。 */
    private Integer refundCount;

    /** 收款总额（payment_record 实际到账，已扣掉失败的支付）。 */
    private BigDecimal grossAmount;

    /** 退款总额。 */
    private BigDecimal refundAmount;

    /** 净收入 = 收款 - 退款。允许为负：退款大于收款的区间是真实存在的。 */
    private BigDecimal netAmount;

    /** 券抵扣总额（只算成交单），用来回答「这段时间让利了多少」。 */
    private BigDecimal couponAmount;

    /** 客单价 = 收款 / 支付笔数；支付笔数为 0 时为 0.00。 */
    private BigDecimal avgTicket;

    /**
     * 环比增长率（百分数，保留两位，例如 {@code 12.34} 表示 +12.34%）。
     *
     * <p><b>上一区间净收入为 0 时返回 null</b>，不返回 0 也不返回 999999。
     * 除以 0 没有数学意义，返回 0 会让「从 0 涨到 100 元」看起来像「毫无增长」，
     * 返回一个大数又会被前端画成夸张的柱子。null 让前端显示「—」，这是最诚实的表达。
     */
    private BigDecimal growthRate;

    /** 环比对照区间的起止（与本次区间等长、紧邻其前）。 */
    private LocalDate compareFrom;
    private LocalDate compareTo;

    /** 上一区间的净收入，用于「点开看原始值」。 */
    private BigDecimal previousNetAmount;

    /** 上一区间的收款总额。 */
    private BigDecimal previousGrossAmount;

    /** 上一区间的支付笔数。 */
    private Integer previousPaidCount;

    /**
     * 环比增长率的人类可读说明。
     *
     * <p>把「涨/跌/持平/无对照」这个判断放在后端：三个端都要显示同一句话，
     * 各写一遍必然出现「+0.00% 显示成上涨」这类边界差异。
     */
    private String growthText;
}
