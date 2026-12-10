package com.yunshan.stock;

import com.yunshan.stock.dto.StockItem;
import com.yunshan.stock.entity.DishStock;
import com.yunshan.stock.mapper.DishStockMapper;
import com.yunshan.stock.mapper.StockSoldoutRecordMapper;
import com.yunshan.stock.service.DishStockService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 库存并发专测：超卖与重复沽清。
 *
 * <p><b>为什么必须用真并发而不是循环</b>：库存的条件更新是一种「抢」——
 * 多个请求必须在<b>同一瞬间</b>打在同一行上，才能压到「都读到 sold_count=99、
 * 都想写 100」的那个窗口。串行循环 200 次，每次之间隔着几毫秒的 SQL 往返，
 * 根本撞不上，只会得到一个假的绿。
 *
 * <p>用 {@link CountDownLatch} 做「发令枪」：所有线程先 await，主线程
 * {@code countDown()} 后同时冲。这比 {@code CyclicBarrier} 更适合本场景——
 * barrier 要求所有线程都到达才能继续，某个线程慢了会拖住全部；
 * latch 只要一声令下，谁先到谁先抢，更接近真实的抢购。
 *
 * <p><b>不变式（任何一次运行都必须成立）</b>：
 * <ol>
 *   <li>成功扣减的总份数 ≤ 库存总量，且 {@code sold_count == 成功份数}；</li>
 *   <li>{@code sold_count} 绝不能超过 {@code total_stock}（超卖的定义）；</li>
 *   <li>并发沽清只写一条记录，且最终状态一定是沽清。</li>
 * </ol>
 */
@SpringBootTest
@com.yunshan.testsupport.CleanExtensionTables
class StockConcurrencyTest {

    /** 独立日期，不碰真实业务数据。 */
    private static final LocalDate TEST_DATE = LocalDate.of(2099, 2, 20);

    /** 线程数：够多才能压出竞争，又不至于让连接池（max 10）排长队。 */
    private static final int THREADS = 16;

    @Autowired
    private DishStockService dishStockService;

    @Autowired
    private DishStockMapper dishStockMapper;

    @Autowired
    private StockSoldoutRecordMapper soldoutRecordMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<Long> createdDishes = new ArrayList<>();

    @BeforeEach
    void setUp() {
        createdDishes.clear();
    }

    @AfterEach
    void tearDown() {
        for (Long dishId : createdDishes) {
            jdbcTemplate.update("DELETE FROM dish_stock WHERE dish_id = ?", dishId);
            jdbcTemplate.update("DELETE FROM stock_soldout_record WHERE dish_id = ?", dishId);
            jdbcTemplate.update("DELETE FROM shopping_cart WHERE dish_id = ?", dishId);
            jdbcTemplate.update("DELETE FROM dish WHERE id = ?", dishId);
        }
        createdDishes.clear();
    }

    // ==================================================================
    // 1. 并发扣减不超卖
    // ==================================================================

    @Test
    @DisplayName("并发扣减：20 份库存被 16 个线程各抢 2 份，成功总数不超过 20 且不超卖")
    void concurrentDeductShouldNotOversell() throws Exception {
        long dishId = createDish("并发扣减菜");
        final int total = 20;
        final int qtyPerThread = 2;
        dishStockService.setStock(dishId, TEST_DATE, total);

        CountDownLatch ready = new CountDownLatch(THREADS);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(THREADS);

        AtomicInteger successThreads = new AtomicInteger();
        AtomicInteger failedThreads = new AtomicInteger();
        List<Throwable> unexpected = Collections.synchronizedList(new ArrayList<>());

        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        try {
            for (int i = 0; i < THREADS; i++) {
                pool.submit(() -> {
                    ready.countDown();
                    try {
                        // 所有线程在这里等同一枪，确保真的同时冲
                        start.await(10, TimeUnit.SECONDS);
                        dishStockService.deductForOrder(
                                Collections.singletonList(new StockItem(dishId, qtyPerThread)), TEST_DATE);
                        successThreads.incrementAndGet();
                    } catch (com.yunshan.common.exception.BusinessException e) {
                        // 库存不够属于预期结果，不算异常
                        failedThreads.incrementAndGet();
                    } catch (Throwable t) {
                        unexpected.add(t);
                    } finally {
                        done.countDown();
                    }
                });
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS), "线程没有全部就绪，测试环境有问题");
            start.countDown();
            assertTrue(done.await(30, TimeUnit.SECONDS), "并发扣减超时未结束");
        } finally {
            pool.shutdownNow();
        }

        assertTrue(unexpected.isEmpty(),
                "扣减出现非业务异常（说明条件更新被写成了读-改-写或加了错误的重试）："
                        + (unexpected.isEmpty() ? "" : unexpected.get(0).toString()));

        DishStock stock = dishStockMapper.selectOneByDishAndDate(dishId, TEST_DATE);
        assertNotNull(stock);
        int sold = stock.getSoldCount();
        int totalStock = stock.getTotalStock();

        // 核心断言 1：绝不超卖
        assertTrue(sold <= totalStock,
                "超卖了！total=" + totalStock + " 但 sold=" + sold
                        + "（sold_count 超过 total_stock 就是多发了一份货）");

        // 核心断言 2：已售数必须等于「成功线程数 × 每单份数」——不能多扣也不能少扣
        assertEquals(successThreads.get() * qtyPerThread, sold,
                "已售数与成功次数对不上：success=" + successThreads.get()
                        + " × " + qtyPerThread + " ≠ sold=" + sold);

        // 核心断言 3：20 份 / 每单 2 份，最多 10 单成功，其余必须失败（不能全部"成功"）
        assertTrue(successThreads.get() <= total / qtyPerThread,
                "成功次数超过库存能支撑的上限：success=" + successThreads.get()
                        + "，上限=" + (total / qtyPerThread));
        assertTrue(failedThreads.get() > 0,
                "16 个线程各抢 2 份只有 10 个能成，必须有线程失败；"
                        + "全部成功说明条件更新没生效");

        System.out.println("[库存并发] 库存=" + totalStock + " 成功线程=" + successThreads.get()
                + " 失败线程=" + failedThreads.get() + " 最终已售=" + sold);
    }

    // ==================================================================
    // 2. 并发沽清只生效一次
    // ==================================================================

    @Test
    @DisplayName("并发沽清：10 个请求同时沽清同一道菜，只写一条记录，最终状态为已沽清")
    void concurrentSoldoutShouldTakeEffectOnce() throws Exception {
        long dishId = createDish("并发沽清菜");
        dishStockService.setStock(dishId, TEST_DATE, 50);

        final int threads = 10;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);

        AtomicInteger succeeded = new AtomicInteger();
        List<Throwable> unexpected = Collections.synchronizedList(new ArrayList<>());

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            for (int i = 0; i < threads; i++) {
                final long operatorId = 1L;
                final String reason = "并发沽清竞态测试";
                pool.submit(() -> {
                    ready.countDown();
                    try {
                        start.await(10, TimeUnit.SECONDS);
                        dishStockService.soldout(dishId, TEST_DATE, reason, operatorId);
                        succeeded.incrementAndGet();
                    } catch (Throwable t) {
                        unexpected.add(t);
                    } finally {
                        done.countDown();
                    }
                });
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS), "线程没有全部就绪");
            start.countDown();
            assertTrue(done.await(30, TimeUnit.SECONDS), "并发沽清超时未结束");
        } finally {
            pool.shutdownNow();
        }

        assertTrue(unexpected.isEmpty(),
                "并发沽清不该抛异常（已沽清是幂等返回，不是错误）："
                        + (unexpected.isEmpty() ? "" : unexpected.get(0).toString()));

        // 核心断言 1：最终状态一定是已沽清
        DishStock stock = dishStockMapper.selectOneByDishAndDate(dishId, TEST_DATE);
        assertNotNull(stock);
        assertEquals(1, stock.getSoldout().intValue(), "并发沽清后最终状态必须是已沽清");

        // 核心断言 2：记录只有一条——CAS 的 soldout <> 目标值 保证了只有赢家写记录
        int records = soldoutRecordMapper.countByDishAndDate(dishId, TEST_DATE);
        assertEquals(1, records,
                "10 个并发沽清只允许留 1 条记录，实际 " + records
                        + " 条（说明 getSoldout 的老值判断被写成了非原子操作）");

        // 核心断言 3：所有请求都"成功"返回了（幂等语义），但只有一个真的改变了状态
        assertEquals(threads, succeeded.get(),
                "已沽清时再沽清应幂等成功返回，而不是抛错；成功=" + succeeded.get());

        // 核心断言 4：那条唯一的记录内容正确
        com.yunshan.stock.entity.StockSoldoutRecord record = soldoutRecordMapper.selectLatest(dishId, TEST_DATE);
        assertNotNull(record);
        assertEquals(1, record.getAction().intValue());
        assertEquals("并发沽清竞态测试", record.getReason());

        System.out.println("[库存并发] 并发沽清 " + threads + " 次 → 记录 " + records
                + " 条，最终 soldout=" + stock.getSoldout());
    }

    // ==================================================================
    // 工具
    // ==================================================================

    private long createDish(String name) {
        jdbcTemplate.update("INSERT INTO dish (name, category_id, price, status, sort, deleted) "
                + "VALUES (?, 1, 25.00, 1, 999, 0)", name);
        Long id = jdbcTemplate.queryForObject(
                "SELECT id FROM dish WHERE name = ? AND deleted = 0 ORDER BY id DESC LIMIT 1",
                Long.class, name);
        assertNotNull(id, "菜品插入失败");
        createdDishes.add(id);
        return id;
    }
}
