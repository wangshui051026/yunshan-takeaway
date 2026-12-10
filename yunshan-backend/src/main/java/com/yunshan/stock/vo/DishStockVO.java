package com.yunshan.stock.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 库存展示（商家端列表 / 低库存预警共用）。
 *
 * <p>字段分三块：
 * <ol>
 *   <li>菜品信息：{@code dishId / dishName / price}；</li>
 *   <li>库存数字：{@code totalStock / soldCount / remainCount}；</li>
 *   <li>算出来的展示态：{@code soldout / unlimited / soldoutPercent}。</li>
 * </ol>
 *
 * <p><b>{@code remainCount} 是后端算的，不是前端拿两个数相减</b>：
 * 「不限量」时剩余是 null（没有意义），前端自己减会减出 {@code 0 - 5 = -5}，
 * 页面上就会出现「仅剩 -5 份」。把「什么情况下没有剩余」这个判断留在后端，
 * 前端只负责显示。
 *
 * <p>同理 {@code soldout} 返回的是<b>最终能不能卖</b>（手工沽清 或 已卖完），
 * 而不是数据库里的 {@code soldout} 列。前端只关心「这道菜现在能不能点」，
 * 手工沽清和卖完在 UI 上是同一件事；要分辨原因就看 {@code soldoutReason}。
 */
@Data
public class DishStockVO {

    private Long dishId;
    private String dishName;

    /** 菜品上架状态：1 起售 / 0 停售。停售但库存有记录时列表仍会显示，标记出来避免误判。 */
    private Integer dishStatus;

    private BigDecimal price;

    /** 当日总量；0 表示不限量。 */
    private Integer totalStock;

    /** 已售数量。库存记录还没初始化时按 0 返回（不是 null，前端不该为它写判空）。 */
    private Integer soldCount;

    /** 剩余份数；不限量时为 null。 */
    private Integer remainCount;

    /** 是否不限量（totalStock == 0）。 */
    private Boolean unlimited;

    /** 当前是否不可售：手工沽清 或 已卖完。 */
    private Boolean soldout;

    /**
     * 不可售原因的文案，可直接展示。
     * <p>可售时为 null。区分「已沽清」与「已售完」是刻意的——
     * 商家看到「已售完」会去补货，看到「已沽清」会去想「我什么时候关的」。
     */
    private String soldoutReason;

    /** 售出百分比（0-100，四舍五入到整数）；不限量时为 null。 */
    private Integer soldoutPercent;

    private LocalDate stockDate;
}
