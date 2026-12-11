package com.yunshan.finance.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * 时段分布的一项（0-23 时）。
 *
 * <p>固定返回 24 项，没有单的小时补 0 而不是省略——
 * 前端画柱状图时不需要自己补空位，坐标轴也永远是完整的 24 格。
 * 少了这个约定，凌晨 3 点没单的那根柱子会消失，早高峰的柱子被挤到图表最左边，
 * 读图的人会以为「凌晨也是高峰」。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class HourlyDistributionVO {

    /** 小时，0-23。 */
    private Integer hour;

    /** 展示标签，如 {@code 09:00}。 */
    private String label;

    /** 该小时的成交单量。 */
    private Integer orderCount;

    /** 该小时的订单金额。 */
    private BigDecimal amount;

    /**
     * 占全天单量的百分比（0-100，保留一位小数）。
     *
     * <p>由 Service 统一算：把百分比计算放到前端，三个端会各算一遍，
     * 加起来可能是 99.9% 或 100.1%，财务看到会来问为什么。
     */
    private BigDecimal percent;
}
