package com.yunshan.member;

import com.yunshan.common.exception.BusinessException;
import com.yunshan.member.entity.UserPoints;
import com.yunshan.member.entity.UserPointsLog;
import com.yunshan.member.mapper.UserPointsLogMapper;
import com.yunshan.member.mapper.UserPointsMapper;
import com.yunshan.member.service.PointsService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 积分扣减（W12）：正常扣减、余额不足拒绝、100 积分 = 1 元、单笔最多抵 50%。
 *
 * <p>三个结论性断言：
 * <ol>
 *   <li>余额不足时<b>必须抛业务异常且余额不变</b> —— 扣一半、扣成负数都是事故；</li>
 *   <li>汇率只有 100:1 一种，且向下取整（不能因为四舍五入多抵一分钱）；</li>
 *   <li>抵扣上限是两个约束取小：订单金额 50% 与账户余额，缺一不可。</li>
 * </ol>
 *
 * <p>并发用例用 {@code CountDownLatch} + 多线程<b>真并发</b>：
 * 串行 20 次扣减测不出 CAS 有没有生效（压力被摊开，每次都落在「余额够」的路径上）。
 */
@SpringBootTest
@com.yunshan.testsupport.CleanExtensionTables
class PointsDeductTest {

    private static final long TEST_USER = 9_900_000_002L;
    private static final long ORDER = 9_800_000_011L;

    @Autowired
    private PointsService pointsService;

    @Autowired
    private UserPointsMapper userPointsMapper;

    @Autowired
    private UserPointsLogMapper userPointsLogMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("DELETE FROM user_points_log WHERE user_id = ?", TEST_USER);
        jdbcTemplate.update("DELETE FROM user_points WHERE user_id = ?", TEST_USER);
    }

    @Test
    @DisplayName("正常扣减：余额 500 扣 300 剩 200，流水记 -300 且 balance_after 为 200")
    void deductNormally() {
        seedBalance(500);

        int deducted = pointsService.deduct(TEST_USER, 300, null, "兑换消耗");

        assertEquals(300, deducted);
        assertEquals(200, pointsService.balanceOf(TEST_USER), "余额要真的减掉");

        UserPointsLog log = latestLog();
        assertEquals(-300, log.getChangeAmount(), "消耗流水是负数");
        assertEquals(200, log.getBalanceAfter(), "balance_after 必须是变动后的真实余额");
        assertEquals(UserPointsLog.TYPE_CONSUME, log.getType());
    }

    @Test
    @DisplayName("余额不足拒绝：余额 100 扣 300 抛业务异常，余额与流水都不变（事务回滚）")
    void deductRejectedWhenInsufficient() {
        seedBalance(100);

        BusinessException e = assertThrows(BusinessException.class,
                () -> pointsService.deduct(TEST_USER, 300, null, "兑换消耗"));
        assertTrue(e.getMessage().contains("积分不足"), "错误信息要说清是什么：" + e.getMessage());
        assertTrue(e.getMessage().contains("100"), "还要说清当前可用多少，用户才知道差多少：" + e.getMessage());

        assertEquals(100, pointsService.balanceOf(TEST_USER), "失败的扣减不能改余额");
        Integer logCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM user_points_log WHERE user_id = ?", Integer.class, TEST_USER);
        assertEquals(0, logCount, "失败的扣减要连流水一起回滚，不能留假账");
    }

    @Test
    @DisplayName("积分抵钱：100 积分 = 1 元；9 分抵 0.09 元，12345 分抵 123.45 元")
    void pointsToMoneyUses100PerYuan() {
        assertEquals(new BigDecimal("1.00"), pointsService.calcPointsDeduct(100));
        assertEquals(new BigDecimal("0.09"), pointsService.calcPointsDeduct(9));
        assertEquals(new BigDecimal("123.45"), pointsService.calcPointsDeduct(12345));
        assertEquals(new BigDecimal("0.00"), pointsService.calcPointsDeduct(0));
        assertEquals(new BigDecimal("0.00"), pointsService.calcPointsDeduct(-50));
        assertEquals(100, PointsService.POINTS_PER_YUAN);
    }

    @Test
    @DisplayName("单笔最多抵 50%：100 元订单最多用 5000 分；余额不足时按余额封顶")
    void maxUsableIsHalfOrderAndBalance() {
        seedBalance(10000);
        assertEquals(5000, pointsService.calcMaxUsablePoints(TEST_USER, new BigDecimal("100.00")),
                "100 元订单：50% = 50 元 = 5000 分");

        // 抵扣金额必须真的不超过一半
        BigDecimal deduct = pointsService.calcPointsDeduct(5000);
        assertEquals(0, deduct.compareTo(new BigDecimal("50.00")));

        // 余额比上限小时按余额
        seedBalance(320);
        assertEquals(320, pointsService.calcMaxUsablePoints(TEST_USER, new BigDecimal("100.00")),
                "余额只有 320 分时，最多只能用 320");

        // 小额订单：9.99 元 → 50% = 4.995 元，向下取整到 4.99 元 = 499 分
        seedBalance(10000);
        assertEquals(499, pointsService.calcMaxUsablePoints(TEST_USER, new BigDecimal("9.99")),
                "4.995 元只能换 499 分（4.99 元），不能向上凑成 500 分越过一半");

        // 0 元 / 负数订单没有「最多能用多少」
        assertEquals(0, pointsService.calcMaxUsablePoints(TEST_USER, BigDecimal.ZERO));
        assertEquals(0, pointsService.calcMaxUsablePoints(TEST_USER, null));
    }

    @Test
    @DisplayName("下单用积分抵扣：绑定订单扣分成功；同一订单重复扣不会扣第二次")
    void usePointsOnOrderIsIdempotent() {
        seedBalance(1000);

        assertEquals(600, pointsService.usePoints(TEST_USER, 600, ORDER));
        assertEquals(400, pointsService.balanceOf(TEST_USER));

        // 同一订单再来一次（支付回调重放）：撞 uk_points_order_type，安静返回 0
        assertEquals(0, pointsService.usePoints(TEST_USER, 600, ORDER));
        assertEquals(400, pointsService.balanceOf(TEST_USER), "重复回调不能把余额扣穿");

        // 抵扣必须绑订单，否则退款时无从扣回
        BusinessException e = assertThrows(BusinessException.class,
                () -> pointsService.usePoints(TEST_USER, 100, null));
        assertTrue(e.getMessage().contains("订单"));
    }

    @Test
    @DisplayName("并发扣减只成功到余额为止：500 分被 10 个线程各扣 100，恰好成功 5 次")
    void concurrentDeductStopsAtBalance() throws Exception {
        seedBalance(500);

        int threads = 10;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();
        List<Thread> pool = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            Thread t = new Thread(() -> {
                ready.countDown();
                try {
                    start.await(5, TimeUnit.SECONDS);
                    pointsService.deduct(TEST_USER, 100, null, "并发扣减");
                    success.incrementAndGet();
                } catch (BusinessException ex) {
                    rejected.incrementAndGet();
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                }
            });
            pool.add(t);
            t.start();
        }
        ready.await(5, TimeUnit.SECONDS);
        start.countDown();
        for (Thread t : pool) {
            t.join(10_000);
        }

        assertEquals(5, success.get(), "500 分只够扣 5 次，CAS 必须挡住另外 5 次");
        assertEquals(5, rejected.get(), "被挡住的必须走「积分不足」这条路，而不是静默成功");
        assertEquals(0, pointsService.balanceOf(TEST_USER), "最终余额恰好为 0，不能是负数");
    }

    // ------------------------------------------------------------------

    /** 直接写一条有余额的账户（比走 earn 更快，也不占订单幂等位）。 */
    private void seedBalance(int balance) {
        pointsService.ensureAccount(TEST_USER);
        jdbcTemplate.update("UPDATE user_points SET balance = ?, total_earned = ? WHERE user_id = ?",
                balance, balance, TEST_USER);
    }

    private UserPointsLog latestLog() {
        List<UserPointsLog> rows = userPointsLogMapper.selectRecent(TEST_USER, 1);
        assertNotNull(rows);
        assertTrue(!rows.isEmpty(), "应当至少有一条流水");
        return rows.get(0);
    }
}
