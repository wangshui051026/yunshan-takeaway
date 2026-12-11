package com.yunshan.engage.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 收藏项视图。
 *
 * <p>{@code name / image / price / onSale} 全部是<b>查询时实时 join 出来</b>的，
 * 不在收藏表里存快照：收藏是「指向」，菜品改价、下架必须立刻反映在收藏列表上。
 * 这与订单明细的快照是相反的做法，理由也相反 —— 订单要冻住历史，收藏要跟随现状。
 *
 * <p>{@code onSale=false} 表示目标已下架或已删除。这种项<b>照样返回</b>，
 * 前端灰显提示「已下架」，而不是悄悄从列表里消失（顾客会以为自己的收藏丢了）。
 */
@Data
public class FavoriteVO {

    /** 收藏记录 id（取消收藏时用这个或三元组都行）。 */
    private Long id;

    /** 1 菜品 2 套餐。 */
    private Integer targetType;

    /** 目标 id（下架后可能查不到详情，但仍要回传原始 id）。 */
    private Long targetId;

    /** 目标名称；目标已被物理删除时为「已下架商品」。 */
    private String name;

    private String image;

    /** 当前价格；目标不存在时为 null（前端显示「--」）。 */
    private BigDecimal price;

    /** 是否在售：目标存在且 status=1 才为 true。 */
    private Boolean onSale;

    private LocalDateTime createTime;
}
