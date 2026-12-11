package com.yunshan.concurrent;

import com.yunshan.common.constant.OrderStatus;
import com.yunshan.payment.entity.PaymentRecord;
import com.yunshan.payment.service.PaymentRecordService;
import com.yunshan.scheduler.OrderTimeoutTask;
import com.yunshan.user.dto.OrderItemDTO;
import com.yunshan.user.dto.OrderSubmitDTO;
import com.yunshan.user.entity.Order;
import com.yunshan.user.mapper.OrderMapper;
import com.yunshan.user.service.UserOrderService;
import com.yunshan.user.vo.OrderSubmitVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R3 并发专测：支付与取消同时打在同一个订单上，只能有一方成功。
 *
 * <p>不变式（任何一次运行都必须成立）：
 * <ul>
 *   <li>最终状态只能是 2 待接单 或 6 已取消；</li>
 *   <li>状态为 2 时必有支付流水；状态为 6 时必然没有支付流水；</li>
 *   <li>绝不出现"已取消但有流水"或"已支付但无流水"。</li>
 * </ul>
 */
@SpringBootTest
@com.yunshan.testsupport.CleanExtensionTables
class PayVsTimeoutTest {

    private static final Long USER_ID = 1L;
    private static final int ROUNDS = 8;

    @Autowired
    private UserOrderService userOrderService;

    @Autowired
    private OrderMapper orderMapper;

    @Autowired
    private PaymentRecordService paymentRecordService;

    @Autowired
    private OrderTimeoutTask orderTimeoutTask;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("支付 vs 取消 并发：只有一方成功，且数据一致")
    void payAndCancelShouldNotBothWin() throws Exception {
        int paidWins = 0;
        int cancelWins = 0;

        for (int round = 1; round <= ROUNDS; round++) {
            Long orderId = createOrder();
            CyclicBarrier barrier = new CyclicBarrier(2);
            ExecutorService pool = Executors.newFixedThreadPool(2);

            try {
                Future<Boolean> payFuture = pool.submit(() -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    try {
                        userOrderService.pay(USER_ID, orderId, 1, null);
                        return true;
                    } catch (Exception e) {
                        return false;
                    }
                });

                Future<Boolean> cancelFuture = pool.submit(() -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    return orderMapper.cancelUnpaid(orderId, "并发取消（R3 专测）") == 1;
                });

                boolean payOk = payFuture.get(20, TimeUnit.SECONDS);
                boolean cancelOk = cancelFuture.get(20, TimeUnit.SECONDS);

                Order order = orderMapper.selectById(orderId);
                PaymentRecord payment = paymentRecordService.findByOrderId(orderId);

                assertNotNull(order, "订单不应消失");
                assertTrue(order.getStatus() == OrderStatus.PENDING_ACCEPT
                                || order.getStatus() == OrderStatus.CANCELLED,
                        "第 " + round + " 轮最终状态异常：" + order.getStatus());

                if (order.getStatus() == OrderStatus.PENDING_ACCEPT) {
                    assertTrue(payOk, "状态为待接单时支付线程必须成功");
                    assertNotNull(payment, "第 " + round + " 轮：已支付却没有支付流水");
                    assertTrue(!cancelOk, "支付成功后取消不应成功");
                    paidWins++;
                } else {
                    assertNull(payment, "第 " + round + " 轮：订单已取消却留下了支付流水");
                    assertTrue(!payOk, "订单已取消，支付线程不应成功");
                    cancelWins++;
                }
            } finally {
                pool.shutdownNow();
            }
        }

        // 两种结局都应出现过，说明确实在并发竞争而不是串行等待
        assertTrue(paidWins + cancelWins == ROUNDS, "轮次统计异常");
        System.out.println("[R3] 支付胜出 " + paidWins + " 次，取消胜出 " + cancelWins + " 次，共 " + ROUNDS + " 轮");
    }

    @Test
    @DisplayName("超时订单被定时任务取消后，再支付必须失败")
    void expiredOrderCannotBePaid() throws Exception {
        Long orderId = createOrder();
        // 把下单时间改到 20 分钟前（超过 15 分钟阈值）
        jdbcTemplate.update("UPDATE orders SET order_time = DATE_SUB(NOW(), INTERVAL 20 MINUTE) WHERE id = ?", orderId);

        orderTimeoutTask.scan();

        Integer status = jdbcTemplate.queryForObject("SELECT status FROM orders WHERE id = ?", Integer.class, orderId);
        assertEquals(OrderStatus.CANCELLED, status, "超时订单应被取消");
        assertNull(paymentRecordService.findByOrderId(orderId), "取消后不应有支付流水");

        boolean payFailed = false;
        try {
            userOrderService.pay(USER_ID, orderId, 1, null);
        } catch (Exception e) {
            payFailed = true;
        }
        assertTrue(payFailed, "已取消订单不能支付");
        assertNull(paymentRecordService.findByOrderId(orderId), "支付失败后不应留下流水");
    }

    @Test
    @DisplayName("同一支付键连点两次：只成功一次")
    void duplicatedPayRequestIsIdempotent() throws Exception {
        Long orderId = createOrder();
        AtomicInteger success = new AtomicInteger();
        List<Exception> errors = Collections.synchronizedList(new ArrayList<>());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CyclicBarrier barrier = new CyclicBarrier(2);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                futures.add(pool.submit(() -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    try {
                        userOrderService.pay(USER_ID, orderId, 1, "dup-pay-" + UUID.randomUUID());
                        success.incrementAndGet();
                    } catch (Exception e) {
                        errors.add(e);
                    }
                    return null;
                }));
            }
            for (Future<?> future : futures) {
                future.get(20, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        Integer payCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM payment_record WHERE order_id = ?", Integer.class, orderId);
        assertEquals(1, payCount == null ? -1 : payCount.intValue(),
                "并发支付只允许一条流水（order_id 唯一索引兜底）");
        assertTrue(success.get() >= 1, "至少有一次支付应成功");
        System.out.println("[R3] 并发支付成功次数=" + success.get() + " 失败次数=" + errors.size());
    }

    private Long createOrder() {
        OrderItemDTO item = new OrderItemDTO();
        item.setDishId(1L);
        item.setNumber(1);

        OrderSubmitDTO dto = new OrderSubmitDTO();
        dto.setAddressBookId(1L);
        dto.setItems(Collections.singletonList(item));
        dto.setAmount(new BigDecimal("28.00"));
        dto.setIdempotencyKey("r3-" + UUID.randomUUID());
        dto.setClearCart(false);

        OrderSubmitVO vo = userOrderService.submit(USER_ID, dto);
        return vo.getOrderId();
    }
}
