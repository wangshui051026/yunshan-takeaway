package com.yunshan.stock.mapper;

import java.math.BigDecimal;

/**
 * 库存列表 / 低库存预警的联合查询行（dish × dish_stock）。
 *
 * <p>为什么要有这一层：列表要同时显示「菜品名 + 库存数量」，单查 {@code dish_stock}
 * 拿不到名字，单查 {@code dish} 拿不到数量。JOIN 的结果总得有个载体，
 * 用 Map 的话字段名打错要到运行时才炸，用类能编译期兜住。
 *
 * <p>它只在 mapper 与 service 之间流转，<b>不直接对外暴露</b>——
 * 对外是 {@code DishStockVO}（多了「剩余」「百分比」这些算出来的字段）。
 */
public class DishStockRow {

    private Long stockId;
    private Long dishId;
    private String dishName;
    private Integer dishStatus;
    private BigDecimal price;
    private Integer sort;
    private Integer totalStock;
    private Integer soldCount;
    private Integer soldout;

    public Long getStockId() {
        return stockId;
    }

    public void setStockId(Long stockId) {
        this.stockId = stockId;
    }

    public Long getDishId() {
        return dishId;
    }

    public void setDishId(Long dishId) {
        this.dishId = dishId;
    }

    public String getDishName() {
        return dishName;
    }

    public void setDishName(String dishName) {
        this.dishName = dishName;
    }

    public Integer getDishStatus() {
        return dishStatus;
    }

    public void setDishStatus(Integer dishStatus) {
        this.dishStatus = dishStatus;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public void setPrice(BigDecimal price) {
        this.price = price;
    }

    public Integer getSort() {
        return sort;
    }

    public void setSort(Integer sort) {
        this.sort = sort;
    }

    public Integer getTotalStock() {
        return totalStock;
    }

    public void setTotalStock(Integer totalStock) {
        this.totalStock = totalStock;
    }

    public Integer getSoldCount() {
        return soldCount;
    }

    public void setSoldCount(Integer soldCount) {
        this.soldCount = soldCount;
    }

    public Integer getSoldout() {
        return soldout;
    }

    public void setSoldout(Integer soldout) {
        this.soldout = soldout;
    }
}
