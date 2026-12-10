package com.yunshan.finance.vo;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 分类销售的一项。
 *
 * <p>口径说明（和 {@code FinanceStatsMapper#categorySales} 一致）：
 * <b>只统计单品，不含套餐</b>。套餐在订单明细里没有 {@code dish_id}，
 * 归不到菜品分类下；它有自己的分类体系（{@code category.type=2}），
 * 混进来会让「川菜卖了 200 份」这个数字既不是套餐也不是纯单品。
 *
 * <p>{@code percent} 由 Service 算并<b>保留一位小数</b>：合计可能不等于 100，
 * 这是刻意的取舍——让每一项都真实比让总和凑整更重要，强行凑整会在小类上
 * 造出「卖了 0 份但占 0.1%」的鬼数据。
 */
@Data
public class CategorySalesVO {

    private String categoryName;

    /** 卖出份数（订单明细的 number 之和）。 */
    private Integer quantity;

    /** 销售额（订单明细的 amount 之和，成交单口径）。 */
    private BigDecimal amount;

    /** 占全部单品销售额的百分比，0-100，保留一位小数。 */
    private BigDecimal percent;
}
