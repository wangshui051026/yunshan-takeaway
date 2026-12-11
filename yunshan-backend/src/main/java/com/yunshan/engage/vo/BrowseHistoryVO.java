package com.yunshan.engage.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 浏览记录视图。
 *
 * <p>比收藏少了 {@code onSale}：浏览历史是「我最近看过什么」，
 * 下架的菜也在里面才有意义（顾客想找昨天看的那道菜，即使它下架了）。
 * 前端一般只用来做「继续浏览」入口，不做购买决策，所以不需要在售标记。
 */
@Data
public class BrowseHistoryVO {

    /** 浏览记录 id。 */
    private Long id;

    /** 1 菜品 2 套餐。 */
    private Integer targetType;

    private Long targetId;

    /** 目标名称；目标已被物理删除时为「已下架商品」。 */
    private String name;

    private String image;

    /** 当前价格；目标不存在时为 null。 */
    private BigDecimal price;

    /** 最近一次浏览时间（每次重复浏览都会被刷新，不新增行）。 */
    private LocalDateTime viewTime;
}
