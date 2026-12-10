package com.yunshan.finance.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 财务看板总览：今日 / 本周 / 本月三段 + 关键指标 + 环比。
 *
 * <p><b>为什么这三段要一次请求全给</b>：这三个数字永远一起出现在同一屏上。
 * 拆成三个接口意味着首屏三次往返，其中一次慢就会让整屏缺一块，
 * 并且三个数字来自三个不同时刻的数据库快照——用户会看到「今日」的时间点晚于「本周」，
 * 出现「今日比本周还大」这种逻辑上不可能的画面。
 *
 * <p><b>口径</b>：
 * <ul>
 *   <li>今日 = 今天 00:00 至今；</li>
 *   <li>本周 = 本周一 00:00 至今（周一为一周起点，和 {@code DayOfWeek.getValue()} 对齐）；</li>
 *   <li>本月 = 本月 1 日 00:00 至今；</li>
 *   <li>环比都是「与上一个等长周期」比：今日比昨天、本周比上周同期、本月比上月同期。</li>
 * </ul>
 */
@Data
public class FinanceDashboardVO {

    /** 今日数据。 */
    private Period today;

    /** 本周数据（周一起算）。 */
    private Period thisWeek;

    /** 本月数据（1 日起算）。 */
    private Period thisMonth;

    /** 需要提醒的运营信号（退款率过高、有未封账的过期账等），无异常时为空列表。 */
    private List<String> alerts = new ArrayList<>();

    /**
     * 一段时间的核心指标 + 环比。
     *
     * <p>每一段都带 {@code compareText}：光看「今日净收入 320 元」不知道好坏，
     * 加上「比昨天多 18.5%」才有意义。
     */
    @Data
    public static class Period {
        /** 区间标签，如「今日」「本周」「本月」。 */
        private String label;

        /** 实际统计的起止日期，点开能看到「本周」到底指哪几天。 */
        private String from;
        private String to;

        private Integer orderCount;
        private Integer paidCount;
        private Integer refundCount;
        private BigDecimal grossAmount;
        private BigDecimal refundAmount;
        private BigDecimal netAmount;
        private BigDecimal couponAmount;
        private BigDecimal avgTicket;

        /** 环比增长率（百分数，保留两位）；上一周期为 0 或无法计算时为 null。 */
        private BigDecimal growthRate;

        /** 环比说明文案，直接可展示，如「净收入比昨天 +18.50%」。 */
        private String compareText;

        /**
         * 退款率（百分数，保留两位）= 退款笔数 / 支付笔数。
         *
         * <p>支付笔数为 0 时为 0.00。退款率是这套报表里最能预警的单一指标：
         * 它突然抬高通常意味着出餐或配送出了系统性问题。
         */
        private BigDecimal refundRate;
    }
}
