package com.yunshan.delivery.vo;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 骑手排行榜的一行。
 *
 * <p><b>排序口径（唯一）：先按完成单数降序，单数相同再看平均时长短的在前。</b>
 * 这个次序写死在 {@code DeliveryTaskMapper.selectRank} 的 ORDER BY 里，
 * 不能在 Java 里再排一次 —— 两处排序会让「第 3 名和第 4 名」在刷新之间来回换位。
 *
 * <p><b>为什么榜单里没有「今日在线时长」这类字段</b>：本模块没有打卡/工时表，
 * 上线时间只存在于 {@code rider.status} 的当前值，历史无法追溯。
 * 编一个「在线时长」出来需要新增一张考勤表，不属于配送派单的范围。
 * 榜单只用真实存在的数据：完成单数、评分、平均时长。
 *
 * <p>{@code avgMinutes} 可能为 null：某骑手今天的单全都没有 assign_time
 * （极少见但可能，比如历史数据补录），这时前端显示「—」而不是 0 分钟 ——
 * 0 分钟会被读成「他送得飞快」，那是相反的含义。
 */
@Data
public class RiderRankVO {

    /** 名次，从 1 开始。后端算好，避免前端并列名次的算法各写一套。 */
    private Integer rank;

    private Long riderId;
    private String riderName;
    private String phone;

    /** 统计区间内完成单数。 */
    private Integer doneCount;

    /** 评分 0–5。 */
    private BigDecimal rating;

    /** 平均配送时长（分钟），保留 1 位小数；无数据为 null。 */
    private BigDecimal avgMinutes;
}
