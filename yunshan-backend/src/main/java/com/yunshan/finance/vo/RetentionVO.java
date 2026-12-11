package com.yunshan.finance.vo;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 复购分析。
 *
 * <p><b>三个数必须来自同一次查询</b>，否则会出现「总人数 10、复购 4、新客 7」这种
 * 自相矛盾的报表（分三次查，中间有人下单就对不上了）。见
 * {@code FinanceStatsMapper#customerRetention}。
 *
 * <p>口径定义（复购这个词在业务上有很多种理解，这里钉死一种）：
 * <ul>
 *   <li><b>下单人数</b>：区间内有过成交单（2/3/4/5）的去重顾客数；</li>
 *   <li><b>复购人数</b>：其中在<b>本区间内</b>下了 2 单及以上的人；</li>
 *   <li><b>复购率</b> = 复购人数 / 下单人数；</li>
 *   <li><b>新客</b>：区间开始之前一单都没有的人（真·新客，不是"本区间第一单"）；</li>
 *   <li><b>老客</b> = 下单人数 - 新客数。</li>
 * </ul>
 * 注意「复购」和「老客」是两个不同的问题：一个 3 月就来过的客户，
 * 4 月只下 1 单，他是<b>老客但不复购</b>。合成一个数就回答不了
 * 「客户是在流失还是在回头」。
 */
@Data
public class RetentionVO {

    /** 区间内下过成交单的人数（去重）。 */
    private Integer totalCustomers;

    /** 其中本区间内下 2 单及以上的人数。 */
    private Integer repeatCustomers;

    /** 本区间之前从未成交过的人数（真·新客）。 */
    private Integer newCustomers;

    /** 老客 = 总人数 - 新客。 */
    private Integer returningCustomers;

    /**
     * 复购率（百分数，0-100，保留两位小数）。
     *
     * <p>下单人数为 0 时返回 {@code 0.00} 而不是 null：此时「没有复购」是事实，
     * 返回 null 会让前端在无数据的空区间画出一个破图。
     */
    private BigDecimal repeatRate;

    /** 新客占比（百分数，0-100，保留两位小数）。分母同样为下单人数。 */
    private BigDecimal newCustomerRate;
}
