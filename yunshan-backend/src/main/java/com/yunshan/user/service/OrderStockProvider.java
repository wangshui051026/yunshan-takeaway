package com.yunshan.user.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 库存占用扩展点（W14）。
 *
 * <p><b>它解决什么问题</b>：W12 已经把库存/沽清模块写完了
 * （{@code DishStockService.deductForOrder} / {@code restoreForOrder} 都实现且有测试），
 * 但订单流程从来没调用过它 —— 商家设了「今天只有 20 份宫保鸡丁」，
 * 顾客照样能下 100 单。这是模块做完没接线的典型缺口。
 *
 * <p><b>为什么不直接在 UserOrderService 里注入 DishStockService</b>：
 * 那会让订单模块反向依赖库存模块，而库存模块又要读订单（它需要知道哪些单占了多少），
 * 形成循环依赖。沿用 W12 定下的规矩：领域模块之间只通过接口协作。
 *
 * <p><b>为什么把「占用」和「释放」做成两个方法而不是一个 toggle</b>：
 * 占用的时机是下单（事务内），释放的时机是取消/超时关闭/退款（另一次请求），
 * 两者不在同一个事务里，必须分开调用。
 *
 * <p><b>占用失败为什么不抛异常而是返回 false</b>：抛异常会让调用方被迫
 * try-catch 才能给出友好文案。返回结果 + 一个 message 更直接：
 * 调用方拿到 false 就把 message 转成业务异常抛出去，文案由库存模块提供
 * （它知道是「已沽清」还是「只剩 3 份」）。
 */
public interface OrderStockProvider {

    /**
     * 按订单明细占库存。
     *
     * <p>调用时机：<b>下单事务内</b>，订单与明细落库之后。
     * 放在事务内是因为要能「占用失败就整单回滚」——
     * 顾客点了提交却没货，不应该留下一笔待付款订单占着购物车。
     *
     * <p><b>为什么参数是「原始明细」而不是「纯菜品」</b>：
     * 套餐要靠 {@code setmeal_dish} 展开成子菜，而那张表只有库存模块能读。
     * 订单侧不展开、直接把明细原样传进来，由实现方统一处理，
     * 这样「套餐怎么算库存」这件事只在一个地方有答案。
     *
     * @param orderId 订单 id（仅用于日志与排查）
     * @param lines   订单明细：每行要么是菜品，要么是套餐（二选一）
     * @return 结果；{@code ok=false} 时 {@code message} 是可以直接给顾客看的话术
     */
    StockOccupyResult occupy(Long orderId, List<OrderLine> lines);

    /**
     * 释放订单占用的库存。
     *
     * <p>调用时机：订单取消、超时关闭、退款。<b>必须可重复调用</b>——
     * 取消链路会被重试（用户点两次、定时任务补跑），
     * 重复释放的后果是「已售数变成负数」，所以实现方要自己兜住。
     *
     * <p>不返回结果：释放失败不应该阻断取消流程。库存对不上是内部一致性问题，
     * 而「顾客取消不了订单」是用户可见的故障，后者严重得多。
     */
    void release(Long orderId, List<OrderLine> lines);

    /**
     * 提供方名称，日志与排查用。
     */
    String providerName();

    /**
     * 订单里的一行：菜品或套餐，二选一。
     *
     * <p>与 {@link StockItem} 的区别：StockItem 是「扣库存的单位」（纯菜品），
     * OrderLine 是「订单里的原始行」（可能是套餐）。两种语义不能混用，
     * 所以分成两个类而不是一个带可选字段的类 —— 混用的后果是
     * 某处忘了展开套餐，套餐就白卖了。
     */
    class OrderLine {
        private Long dishId;
        private Long setmealId;
        private int qty;

        public OrderLine() {
        }

        public static OrderLine dish(Long dishId, int qty) {
            OrderLine line = new OrderLine();
            line.dishId = dishId;
            line.qty = qty;
            return line;
        }

        public static OrderLine setmeal(Long setmealId, int qty) {
            OrderLine line = new OrderLine();
            line.setmealId = setmealId;
            line.qty = qty;
            return line;
        }

        public Long getDishId() {
            return dishId;
        }

        public Long getSetmealId() {
            return setmealId;
        }

        public int getQty() {
            return qty;
        }

        public boolean isSetmeal() {
            return setmealId != null;
        }
    }

    /**
     * 一条明细：菜品 + 数量。
     *
     * <p>只认菜品不认套餐：套餐的库存由它的子菜决定，
     * 套餐明细在订单里存的是 {@code setmeal_id}，展开子菜是库存模块的职责
     * （它有 {@code setmeal_dish} 的读权限，订单模块没有）。
     * 所以这里传的是「订单里出现的所有菜品」，套餐由实现方自行展开。
     */
    class StockItem {
        private Long dishId;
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

    /**
     * 占用结果。
     *
     * <p>用静态工厂而不是构造函数：调用方只关心两种情形，
     * 让 {@code ok(occupied)} / {@code fail(message)} 把意图写在代码里。
     */
    class StockOccupyResult {
        private final boolean ok;
        private final String message;
        /** 实际被扣减的项；释放时按这个列表还，不要用原始明细（可能部分失败）。 */
        private final List<StockItem> occupied;

        private StockOccupyResult(boolean ok, String message, List<StockItem> occupied) {
            this.ok = ok;
            this.message = message;
            this.occupied = occupied == null ? Collections.emptyList() : occupied;
        }

        public static StockOccupyResult ok(List<StockItem> occupied) {
            return new StockOccupyResult(true, "成功", occupied);
        }

        public static StockOccupyResult fail(String message) {
            return new StockOccupyResult(false, message, Collections.emptyList());
        }

        public boolean isOk() {
            return ok;
        }

        public String getMessage() {
            return message;
        }

        public List<StockItem> getOccupied() {
            return occupied;
        }

        /**
         * 按菜品合并数量。
         *
         * <p><b>为什么调用方要做这件事</b>：购物车里同一道菜可能分两行
         * （不同口味），而库存是按菜品计的。不合并的话，
         * 「每行各买 3 份、库存 5 份」会被判成两行都通过（3 ≤ 5），
         * 合计 6 份超量。这个合并逻辑放在接口层，任何实现都不会漏。
         */
        public static List<StockItem> merge(List<StockItem> items) {
            if (items == null || items.isEmpty()) {
                return Collections.emptyList();
            }
            Map<Long, Integer> byDish = new HashMap<>();
            for (StockItem item : items) {
                if (item == null || item.getDishId() == null || item.getQty() <= 0) {
                    continue;
                }
                byDish.merge(item.getDishId(), item.getQty(), Integer::sum);
            }
            List<StockItem> merged = new ArrayList<>(byDish.size());
            for (Map.Entry<Long, Integer> e : byDish.entrySet()) {
                merged.add(new StockItem(e.getKey(), e.getValue()));
            }
            return merged;
        }
    }
}
