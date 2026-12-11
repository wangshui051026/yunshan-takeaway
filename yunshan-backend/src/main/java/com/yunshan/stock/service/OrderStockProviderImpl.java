package com.yunshan.stock.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yunshan.shop.entity.SetmealDish;
import com.yunshan.shop.mapper.SetmealDishMapper;
import com.yunshan.user.service.OrderStockProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 订单库存扩展点的库存模块实现（W14）。
 *
 * <p><b>这个类存在的唯一理由</b>：把 W12 写好但没接线的
 * {@link DishStockService} 接到订单流程上。没有它，
 * 商家设「今天只有 20 份」是无效的——顾客照样能下 100 单。
 *
 * <p><b>为什么实现放在 stock 包而不是 user 包</b>：接口在 user 包
 * （订单模块定义契约），实现在 stock 包（库存模块提供能力）。
 * 依赖方向是 stock → user，user 不认识 stock，所以不成环。
 *
 * <p><b>套餐怎么算库存</b>：套餐本身没有库存行，可售量由子菜决定。
 * 一份「双人套餐」含 1 份宫保鸡丁 + 2 份米饭，卖 3 份套餐要扣
 * 3 份宫保鸡丁 + 6 份米饭。展开由 {@link #expandSetmeal} 负责，
 * 订单侧先展开再调 {@link #occupy}——
 * 这样 {@code occupy} 收到的永远是「纯菜品 + 数量」，实现简单、也没法传错。
 */
@Component
public class OrderStockProviderImpl implements OrderStockProvider {

    private static final Logger log = LoggerFactory.getLogger(OrderStockProviderImpl.class);

    private final DishStockService dishStockService;
    private final SetmealDishMapper setmealDishMapper;

    public OrderStockProviderImpl(DishStockService dishStockService,
                                  SetmealDishMapper setmealDishMapper) {
        this.dishStockService = dishStockService;
        this.setmealDishMapper = setmealDishMapper;
    }

    @Override
    public String providerName() {
        return "dish-stock";
    }

    /**
     * 占库存。
     *
     * <p>收到的 items 已经是「纯菜品 + 数量」，这里只做合并去重后交给
     * {@code DishStockService.deductForOrder}（原子 SQL + 事务）。
     *
     * <p><b>异常转成 fail 结果</b>：库存模块抛的
     * {@code BusinessException("「宫保鸡丁」今日仅剩 3 份...")}
     * 本身就是给顾客看的文案，直接透传比重新拼一句更准确。
     */
    @Override
    public StockOccupyResult occupy(Long orderId, List<OrderLine> lines) {
        List<StockItem> merged = expandLines(lines);
        if (merged.isEmpty()) {
            return StockOccupyResult.ok(merged);
        }
        try {
            List<com.yunshan.stock.dto.StockItem> forStock = toStockItems(merged);
            List<com.yunshan.stock.dto.StockItem> occupied = dishStockService.deductForOrder(forStock);

            // 回填「实际扣掉的」：release 时按这个列表还，不用原始明细
            List<StockItem> result = new ArrayList<>(occupied.size());
            for (com.yunshan.stock.dto.StockItem item : occupied) {
                result.add(new StockItem(item.getDishId(), item.getQty()));
            }
            log.info("订单占库存成功 orderId={} dishes={}", orderId, result.size());
            return StockOccupyResult.ok(result);
        } catch (Exception e) {
            log.warn("订单占库存失败 orderId={} reason={}", orderId, e.getMessage());
            return StockOccupyResult.fail(e.getMessage() == null
                    ? "部分菜品库存不足，请调整后重试" : e.getMessage());
        }
    }

    /**
     * 释放库存。
     *
     * <p><b>为什么不抛异常</b>：这是取消/退款链路的一环，
     * 库存回滚失败不该让顾客取消不了订单。
     * {@code DishStockService.restoreForOrder} 内部已做「单条失败只记 warn、
     * 继续处理其余」，这里再兜一层防意外运行时异常。
     */
    @Override
    public void release(Long orderId, List<OrderLine> lines) {
        List<StockItem> merged = expandLines(lines);
        if (merged.isEmpty()) {
            return;
        }
        try {
            dishStockService.restoreForOrder(toStockItems(merged));
            log.info("订单释放库存 orderId={} dishes={}", orderId, merged.size());
        } catch (Exception e) {
            log.error("订单释放库存失败（不影响取消流程）orderId={}", orderId, e);
        }
    }

    /**
     * 把订单原始明细展开成「纯菜品 + 合并后的数量」。
     *
     * <p>两件事：套餐展开成子菜、同菜多行合并。
     *
     * <p><b>为什么必须合并</b>：购物车里同一道菜可能分两行（不同口味），
     * 而库存是按菜品计的。不合并的话「每行各 3 份、库存 5 份」
     * 会被判成两行都通过（3 ≤ 5），合计 6 份超量。
     */
    private List<StockItem> expandLines(List<OrderLine> lines) {
        if (lines == null || lines.isEmpty()) {
            return new ArrayList<>();
        }
        List<StockItem> flat = new ArrayList<>();
        for (OrderLine line : lines) {
            if (line == null || line.getQty() <= 0) {
                continue;
            }
            if (line.isSetmeal()) {
                flat.addAll(expandSetmeal(line.getSetmealId(), line.getQty()));
            } else if (line.getDishId() != null) {
                flat.add(new StockItem(line.getDishId(), line.getQty()));
            }
        }
        return StockOccupyResult.merge(flat);
    }

    /**
     * 把一个套餐展开成它需要的子菜。
     *
     * <p>{@code setmeal_dish} 只有本模块能读（订单模块的 mapper 不碰这张表），
     * 所以展开必须在这里做。
     *
     * @param setmealId 套餐 id
     * @param number    买了多少份这个套餐
     * @return 子菜列表（数量已按份数放大）；套餐无子菜时返回空列表
     */
    List<StockItem> expandSetmeal(Long setmealId, int number) {
        List<StockItem> result = new ArrayList<>();
        if (setmealId == null || number <= 0) {
            return result;
        }
        List<SetmealDish> relations = setmealDishMapper.selectList(
                new LambdaQueryWrapper<SetmealDish>().eq(SetmealDish::getSetmealId, setmealId));
        for (SetmealDish relation : relations) {
            Integer copies = relation.getCopies() == null ? 1 : relation.getCopies();
            if (relation.getDishId() == null || copies <= 0) {
                continue;
            }
            result.add(new StockItem(relation.getDishId(), copies * number));
        }
        return result;
    }

    private List<com.yunshan.stock.dto.StockItem> toStockItems(List<StockItem> merged) {
        List<com.yunshan.stock.dto.StockItem> forStock = new ArrayList<>(merged.size());
        for (StockItem item : merged) {
            forStock.add(new com.yunshan.stock.dto.StockItem(item.getDishId(), item.getQty()));
        }
        return forStock;
    }
}
