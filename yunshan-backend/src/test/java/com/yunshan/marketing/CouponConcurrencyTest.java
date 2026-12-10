package com.yunshan.marketing;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import com.yunshan.marketing.mapper.CouponMapper;
import com.yunshan.marketing.service.CouponService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 券并发测试：限量券不超发、同一张券只核销一次。
 *
 * <p><b>为什么必须用真并发（CountDownLatch + 多线程）</b>：
 * 项目里有过明确教训——「串行循环 200 次测并发」压力被摊开，一秒只落几单，
 * 恰好吃不到那个碰撞条件（见 {@code AGENTS.md} 反例 2 与 {@code OrderNumberUniqueTest}）。
 * 领券的竞态窗口在「读剩余量」与「改 count」之间，只有让 N 个线程在同一瞬间冲进去才会暴露。
 *
 * <p><b>两个用例各盯一条铁律</b>：
 * <ol>
 *   <li><b>发行量靠 CAS 守</b>：20 个线程抢 5 张券，成功数必须<b>正好 5</b>，
 *       少一张是丢单，多一张是超发——两个方向都要断言。</li>
 *   <li><b>核销靠唯一索引守</b>：同一张券被 10 个线程同时拿去绑不同订单，
 *       只能成功一次。这条即使 CAS 全部漏掉，{@code uk_coupon_use} 也会兜住。</li>
 * </ol>
 *
 * <p><b>前置条件</b>：需要先执行 {@code db/schema-extension.sql} 建出三张券表。
 */
@SpringBootTest
@AutoConfigureMockMvc
@com.yunshan.testsupport.CleanExtensionTables
class CouponConcurrencyTest {

    private static final Logger log = LoggerFactory.getLogger(CouponConcurrencyTest.class);

    /** 抢券的线程数：要明显大于发行量，才能压出「多个人同时看到还剩最后一张」的场景。 */
    private static final int CLAIM_THREADS = 20;
    /** 限量券的发行量。 */
    private static final int LIMITED_COUNT = 5;
    /** 同一张券并发核销的线程数。 */
    private static final int LOCK_THREADS = 10;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CouponService couponService;

    @Autowired
    private CouponMapper couponMapper;

    private String shopToken;
    private String userToken;

    @BeforeEach
    void setUp() throws Exception {
        shopToken = login("/api/shop/auth/login", "{\"username\":\"shop01\",\"password\":\"123456\"}");
        userToken = login("/api/user/auth/login", "{\"phone\":\"13800138000\",\"code\":\"1234\"}");
    }

    // ------------------------------------------------------------------
    // 1. 并发领券不超发
    // ------------------------------------------------------------------

    @Test
    @DisplayName("20 个线程同时抢 5 张限量券：只成功 5 次，issued_count 精确等于 5，一张都不超发")
    void concurrentClaimShouldNotOversell() throws Exception {
        long templateId = createLimitedTemplate(LIMITED_COUNT);

        AtomicInteger success = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();
        List<String> unexpected = java.util.Collections.synchronizedList(new ArrayList<>());
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(CLAIM_THREADS);

        for (int i = 0; i < CLAIM_THREADS; i++) {
            new Thread(() -> {
                try {
                    // 所有线程在这里等同一个信号：只有一起冲进去，才会撞上同一个竞态窗口
                    start.await();
                    String json = mockMvc.perform(post("/api/user/coupon/claim/" + templateId)
                                    .header("Authorization", "Bearer " + userToken))
                            .andReturn().getResponse().getContentAsString();
                    int code = JsonPath.read(json, "$.code");
                    if (code == 200) {
                        success.incrementAndGet();
                    } else if (code == 600 || code == 400) {
                        // 600 领完了 / 400 限领拦住，都是预期的拒绝
                        rejected.incrementAndGet();
                    } else {
                        unexpected.add("code=" + code + " msg=" + JsonPath.read(json, "$.msg"));
                    }
                } catch (Exception e) {
                    unexpected.add("异常 " + e.getClass().getSimpleName() + ": " + e.getMessage());
                } finally {
                    done.countDown();
                }
            }).start();
        }

        start.countDown();
        assertTrue(done.await(120, TimeUnit.SECONDS), "并发领券必须在 120 秒内结束");

        assertTrue(unexpected.isEmpty(),
                "不该出现预期外的失败（如重复键没被转成业务异常）：" + head(unexpected));
        assertEquals(LIMITED_COUNT, success.get(),
                "成功数必须<b>正好等于</b>发行量 " + LIMITED_COUNT + "：少了是丢单，多了是超发。"
                        + "实际成功 " + success.get() + " 次，被拒 " + rejected.get() + " 次");

        // 副作用断言：库里的计数比返回码更能说明问题
        MvcResult detail = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/shop/coupon/template/" + templateId)
                        .header("Authorization", "Bearer " + shopToken))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        int issued = JsonPath.read(detail.getResponse().getContentAsString(), "$.data.issuedCount");
        assertEquals(LIMITED_COUNT, issued,
                "已发放数必须精确等于 " + LIMITED_COUNT + "，不能出现 6（超发）或 4（少发）");
        
        // 再核一次真实行数：issued_count 是计数器，券表行数才是事实
        int rows = couponMapper.countUserCoupons(templateId, currentUserId());
        assertTrue(rows <= LIMITED_COUNT,
                "该用户手里的券不能超过发行量，实际 " + rows + " 张");
    }

    // ------------------------------------------------------------------
    // 2. 同一张券并发核销只成功一次
    // ------------------------------------------------------------------

    @Test
    @DisplayName("同一张券被 10 个线程同时核销：只成功一次，其余全部被拒（唯一索引兜底）")
    void concurrentLockShouldSucceedOnce() throws Exception {
        long templateId = createLimitedTemplate(1);
        long couponId = claimOne(templateId);
        assertTrue(couponId > 0, "需要先有一张券才能测核销");

        AtomicInteger success = new AtomicInteger();
        List<String> unexpected = java.util.Collections.synchronizedList(new ArrayList<>());
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(LOCK_THREADS);

        for (int i = 0; i < LOCK_THREADS; i++) {
              // 每个线程用**不同**的订单号：模拟「同一张券被拿去结多笔单」的越权/竞态场景
            final long orderId = 900000L + i;
            new Thread(() -> {
                try {
                    start.await();
                    couponService.lock(currentUserId(), couponId, orderId, new BigDecimal("5.00"));
                    success.incrementAndGet();
                } catch (com.yunshan.common.exception.BusinessException e) {
                    // 券已用掉 / 状态已变 —— 都是预期的拒绝
                } catch (Exception e) {
                    unexpected.add("异常 " + e.getClass().getSimpleName() + ": " + e.getMessage());
                } finally {
                    done.countDown();
                }
            }).start();
        }

        start.countDown();
        assertTrue(done.await(120, TimeUnit.SECONDS), "并发核销必须在 120 秒内结束");

        assertEquals(1, success.get(),
                "同一张券只能核销一次，实际成功 " + success.get() + " 次；"
                        + "超过 1 次说明 CAS 与唯一索引两道防线都被绕过了");
        assertTrue(unexpected.isEmpty(), "不该出现预期外的异常：" + head(unexpected));

        // 最终状态断言：券是「已使用」，并且只绑了一个订单号
        com.yunshan.marketing.entity.Coupon after = couponMapper.selectById(couponId);
        assertEquals(2, after.getStatus().intValue(), "核销成功后状态必须是 2 已使用");
        assertTrue(after.getOrderId() != null && after.getOrderId() >= 900000L && after.getOrderId() < 900000L + LOCK_THREADS,
                "券应当绑定到其中一个订单，实际 orderId=" + after.getOrderId());

        // 重复核销要给出可读提示而不是静默成功
        try {
            couponService.lock(currentUserId(), couponId, 999999L, new BigDecimal("5.00"));
            assertTrue(false, "同一张券二次核销必须失败");
        } catch (com.yunshan.common.exception.BusinessException e) {
            assertTrue(e.getMessage().contains("用掉") || e.getMessage().contains("用一次"),
                    "提示要说清这张券已经用掉了，实际：" + e.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    private long createLimitedTemplate(int totalCount) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", "并发测试券-" + System.nanoTime());
        body.put("type", 1);
        body.put("threshold", "10.00");
        body.put("discount", "2.00");
        body.put("totalCount", totalCount);
        // 限领放宽到总量：让「发行量」成为唯一瓶颈，否则测的是限领不是超发
        body.put("perUserLimit", Math.max(1, totalCount));
        body.put("validDays", 7);
        body.put("scope", 1);

        MvcResult result = mockMvc.perform(post("/api/shop/coupon/template")
                        .header("Authorization", "Bearer " + shopToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return ((Number) JsonPath.read(result.getResponse().getContentAsString(), "$.data.id")).longValue();
    }

    private long claimOne(long templateId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/user/coupon/claim/" + templateId)
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return ((Number) JsonPath.read(result.getResponse().getContentAsString(), "$.data")).longValue();
    }

    /** 顾客端登录返回的 userId；核销接口直接用 Service，需要显式传。 */
    private Long currentUserId() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/user/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"13800138000\",\"code\":\"1234\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return ((Number) JsonPath.read(result.getResponse().getContentAsString(), "$.data.id")).longValue();
    }

    private String head(List<String> list) {
        synchronized (list) {
            return list.subList(0, Math.min(3, list.size())).toString();
        }
    }

    private String login(String url, String body) throws Exception {
        MvcResult result = mockMvc.perform(post(url)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.token");
    }
}
