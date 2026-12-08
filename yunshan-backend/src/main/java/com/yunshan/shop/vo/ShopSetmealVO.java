package com.yunshan.shop.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * 商家端套餐视图：套餐本体 + 内含菜品 + 三个派生金额。
 *
 * <p>{@code originalPrice} / {@code discount} 都由<b>服务端算</b>：
 * 前端自己减一遍，遇到改价或浮点就会显示成「省 ¥5.999999」，
 * 而金额只信后端是这个项目从第一天起的红线。
 */
@Data
public class ShopSetmealVO {

    private Long id;
    private String name;
    private Long categoryId;
    private String categoryName;
    private BigDecimal price;
    private String image;
    private String description;
    private Integer status;

    /** 内含菜品明细（含名称与单价快照）。 */
    private List<Item> dishes;

    /** 内含菜品数量（几道菜，不是几份）。 */
    private Integer dishKinds;

    /** 内含菜品总份数（各 copies 之和）。 */
    private Integer totalCopies;

    /** 单品合计 = Σ(单价快照 × 份数)。 */
    private BigDecimal originalPrice;

    /** 省多少 = 单品合计 − 套餐价；套餐价高于单品合计时为负数（前端要拦，见 Service）。 */
    private BigDecimal discount;

    /** 累计销量（只算 2/3/4/5）。 */
    private Integer soldCount;

    /** 进行中订单数：删除前的拦路条件。 */
    private Integer activeOrders;

    @Data
    public static class Item {
        private Long dishId;
        private String name;
        private BigDecimal price;
        private Integer copies;
        private String image;
        /** 该菜当前是否还在起售：停售的菜在套餐里会显示成灰条，商家要能一眼看到。 */
        private Boolean dishAvailable;
    }
}
