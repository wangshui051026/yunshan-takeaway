package com.yunshan.stock.dto;

import javax.validation.constraints.Min;
import javax.validation.constraints.NotNull;

/**
 * 设置当日库存入参。
 *
 * <p>{@code totalStock} 的口径：
 * <ul>
 *   <li>{@code > 0}：今日限量 N 份；</li>
 *   <li>{@code 0}：不限量（商家不打算管这道菜的份数，卖多少算多少）。</li>
 * </ul>
 * 用 0 表示不限量而不是用 {@code null}：{@code null} 在 HTTP 里既可能表示
 * 「不改这个字段」也可能表示「设成空」，歧义会被前端理解成两种意思；
 * 而 0 是一个明确的业务值。数据库列也是 {@code NOT NULL DEFAULT 0}。
 *
 * <p>{@code dishId} 用 {@code @NotNull} 不给默认值：默认成 1 号菜再让商家
 * 点错了才发现，比直接报「请选择菜品」糟得多。
 */
public class StockSetDTO {

    @NotNull(message = "请选择菜品")
    private Long dishId;

    @NotNull(message = "请填写库存总量")
    @Min(value = 0, message = "库存总量不能为负数；0 表示不限量")
    private Integer totalStock;

    public Long getDishId() {
        return dishId;
    }

    public void setDishId(Long dishId) {
        this.dishId = dishId;
    }

    public Integer getTotalStock() {
        return totalStock;
    }

    public void setTotalStock(Integer totalStock) {
        this.totalStock = totalStock;
    }
}
