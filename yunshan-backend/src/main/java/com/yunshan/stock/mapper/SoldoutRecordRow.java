package com.yunshan.stock.mapper;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 沽清记录联合查询行（stock_soldout_record × dish × employee）。
 *
 * <p>记录表只存 {@code dish_id} 和 {@code operator_id}，展示时要的是
 * 「红烧肉 / 张三」而不是「3 / 7」——JOIN 一次比前端再查两次更省事，
 * 也避免前端拿不到员工姓名时显示成数字 id。
 *
 * <p>两个 JOIN 都用 LEFT JOIN：菜品可能已被逻辑删除、员工可能已离职，
 * 但沽清记录本身仍要能看到（内连接会让这些记录凭空消失）。
 */
public class SoldoutRecordRow {

    private Long id;
    private Long dishId;
    private String dishName;
    private LocalDate stockDate;
    private Integer action;
    private Long operatorId;
    private String operatorName;
    private String reason;
    private LocalDateTime createTime;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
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

    public LocalDate getStockDate() {
        return stockDate;
    }

    public void setStockDate(LocalDate stockDate) {
        this.stockDate = stockDate;
    }

    public Integer getAction() {
        return action;
    }

    public void setAction(Integer action) {
        this.action = action;
    }

    public Long getOperatorId() {
        return operatorId;
    }

    public void setOperatorId(Long operatorId) {
        this.operatorId = operatorId;
    }

    public String getOperatorName() {
        return operatorName;
    }

    public void setOperatorName(String operatorName) {
        this.operatorName = operatorName;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public LocalDateTime getCreateTime() {
        return createTime;
    }

    public void setCreateTime(LocalDateTime createTime) {
        this.createTime = createTime;
    }
}
