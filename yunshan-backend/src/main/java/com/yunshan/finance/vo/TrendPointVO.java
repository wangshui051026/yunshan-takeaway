package com.yunshan.finance.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * 趋势图上的一个点。
 *
 * <p><b>为什么 {@code date} 是 String 而不是 LocalDate</b>：
 * 一个点可能代表一天（{@code 2026-03-05}）、一周（{@code 2026-W10}）或一月
 * （{@code 2026-03}），三种粒度塞不进同一个日期类型。用格式化好的字符串，
 * 前端直接当坐标轴标签用，不需要判断粒度再格式化一遍。
 *
 * <p><b>{@code label} 与 {@code date} 分开</b>：{@code date} 是稳定的 key
 * （给前端做 diff、对齐、拼 URL 用），{@code label} 是给人看的短标签
 * （{@code 03-05} / {@code 03-02 周} / {@code 3月}）。让 key 和 label 各自干一件事。
 *
 * <p><b>{@code amount} 与 {@code netAmount} 是两个不同口径，不要当同一个数用</b>：
 * <ul>
 *   <li>{@code amount}：<b>订单金额</b>——成交单（2/3/4/5）的 {@code orders.amount} 之和，
 *       衡量业务量。券抵扣前的原价，所以它比实际收到的钱大。</li>
 *   <li>{@code netAmount}：<b>净收入</b> = 收款（支付流水） - 退款，
 *       衡量资金流。与日报表、CSV 导出、对账表完全一致。</li>
 * </ul>
 * 两者在跨天退款、券抵扣的场景下本来就不相等。合成一个数会让人以为
 * 「订单金额就是收入」，那是对账差异最常见的来源。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class TrendPointVO {

    /** 稳定的时间标识：天 {@code yyyy-MM-dd}、周 {@code yyyy-'W'ww}、月 {@code yyyy-MM}。 */
    private String date;

    /** 坐标轴上的短标签。 */
    private String label;

    /** 该粒度的成交单量。 */
    private Integer orderCount;

    /** 该粒度的<b>订单金额</b>（成交单的 orders.amount 之和，券抵扣前的原价）。 */
    private BigDecimal amount;

    /** 该粒度的退款总额（退款流水口径）。 */
    private BigDecimal refundAmount;

    /** 该粒度的<b>净收入</b> = 实际收款 - 退款（资金口径，与日报表一致）。 */
    private BigDecimal netAmount;
}
