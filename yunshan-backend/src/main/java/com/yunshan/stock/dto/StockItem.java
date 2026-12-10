package com.yunshan.stock.dto;

/**
 * 扣减 / 回滚库存的最小单位：菜品 + 份数。
 *
 * <p><b>为什么要自己定义一个，而不复用 {@code com.yunshan.user.dto.OrderItemDTO}</b>：
 * OrderItemDTO 属于下单模块，字段会随下单需求变（口味、套餐、赠品、加料……）。
 * 库存模块只需要「哪道菜、几份」，绑定到那个 DTO 意味着下单模块加个字段、
 * 改个校验，库存模块就得跟着重新编译一次——两个模块的生命周期被强行焊死了。
 *
 * <p><b>下单模块怎么用</b>：调用前把明细转成这个类型即可，一行映射：
 * <pre>{@code
 * List<StockItem> items = orderItems.stream()
 *         .filter(i -> i.getDishId() != null)          // 套餐不占菜品库存
 *         .map(i -> new StockItem(i.getDishId(), i.getNumber()))
 *         .collect(Collectors.toList());
 * stockService.deductForOrder(items);
 * }</pre>
 *
 * <p>套餐（{@code setmealId}）不占库存：套餐是菜品的组合，卖出一份套餐
 * 在厨房里消耗的是那几道菜的原料，但「份数」这一层库存是给单品备货用的。
 * 把套餐也算进来会导致同一批原料被扣两次——一次算套餐、一次算套餐里的菜。
 * 这条取舍如果在将来要改成「套餐也限量」，改的是这里，不是每个调用点。
 */
public class StockItem {

    /** 菜品 id；为 null 表示这条明细是套餐，调用方应先过滤掉。 */
    private Long dishId;

    /** 份数，必须 &gt; 0。 */
    private int qty;

    public StockItem() {
    }

    public StockItem(Long dishId, int qty) {
        this.dishId = dishId;
        this.qty = qty;
    }

    public Long getDishId() {
        return dishId;
    }

    public void setDishId(Long dishId) {
        this.dishId = dishId;
    }

    public int getQty() {
        return qty;
    }

    public void setQty(int qty) {
        this.qty = qty;
    }
}
