package com.yunshan.stock.mapper;

/**
 * 库存总览的当日聚合结果（一条 SQL 出四个数）。
 *
 * <p>为什么合成一条 SQL 而不是分四条：四个数都来自同一批行，
 * 分四次查就是四个一致性快照，极端情况下「在售 20 道 + 沽清 3 道」和
 * 「总销量 214 份」会来自不同瞬间而互相对不上。商家看到自相矛盾的数字
 * 就会怀疑整个页面，这比少查几条 SQL 的代价大得多。
 */
public class StockOverviewRow {

    /** 在售：未手工沽清，且没有卖完。 */
    private Integer onSaleCount;

    /** 已沽清：手工沽清，或总量有限且已卖完。 */
    private Integer soldoutCount;

    /** 低库存预警数（剩余少于阈值，阈值由调用方传入）。 */
    private Integer lowStockCount;

    /** 今日总销量（当日所有在售菜品的 sold_count 之和）。 */
    private Integer totalSold;

    public Integer getOnSaleCount() {
        return onSaleCount;
    }

    public void setOnSaleCount(Integer onSaleCount) {
        this.onSaleCount = onSaleCount;
    }

    public Integer getSoldoutCount() {
        return soldoutCount;
    }

    public void setSoldoutCount(Integer soldoutCount) {
        this.soldoutCount = soldoutCount;
    }

    public Integer getLowStockCount() {
        return lowStockCount;
    }

    public void setLowStockCount(Integer lowStockCount) {
        this.lowStockCount = lowStockCount;
    }

    public Integer getTotalSold() {
        return totalSold;
    }

    public void setTotalSold(Integer totalSold) {
        this.totalSold = totalSold;
    }
}
