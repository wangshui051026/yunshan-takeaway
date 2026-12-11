package com.yunshan.delivery;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * 派单并发（配送模块）：同一单被 N 个线程同时派，只有一个能成功。
 *
 * <p><b>为什么必须用真并发</b>：串行调 20 次派单，每次之间隔着几十毫秒，
 * 前一次早就提交完了，后一次看到的状态是「已派」直接被业务校验拦下 ——
 * 这测的是 if 判断，不是并发控制。只有用 {@link CountDownLatch} 让 N 个线程
 * 在同一毫秒冲出起跑线，才会真正撞上「两个请求都读到 status=1」那个窗口。
 *
 * <p><b>这个测试盯的是什么缺陷</b>：如果派单写成
 * <pre>
 *   if (task.getStatus() == 1) { task.setRiderId(x); task.setStatus(2); updateById(task); }
 * </pre>
 * 那么两个线程都能穿过 if，都能 update 成功，结果是：
 * <ul>
 *   <li>任务被派了两次（后写的覆盖前写的），</li>
 *   <li><b>两个骑手的在手数都被 +1</b> —— 一个真在送，另一个被永久占用一格运力。
 *       这个才是一天下来真正会出事的后果：运力凭空少一格，查不出来。</li>
 * </ul>
 * 用 CAS {@code UPDATE ... WHERE order_id=? AND status=1} 之后，
 * 只有一个线程返回 1，另一个返回 0 并回滚它刚占的运力。
 *
 * <p><b>为什么线程数选 8</b>：足以稳定撞上窗口（8 个线程同毫秒起跑，
 * 至少有两个会同时读到 status=1 的概率接近 100%），又不会让本地 MySQL
 * 连接池（maximum-pool-size=10）打满导致无关的超时。
 *
 * <p>并发下用<b>手动派单</b>接口：它和自动派单走的是同一套 CAS 与原子计数，
 * 但把「派给谁」变成可控的，这样能精确断言「只有一个骑手被加了单」。
 */
@SpringBootTest
@AutoConfigureMockMvc
@com.yunshan.testsupport.CleanExtensionTables
class DeliveryConcurrencyTest {

    /** 同时派单的线程数。 */
    private static final int THREADS = 8;

    private static final long DISH_ID = 17L;

    private static final AtomicInteger PHONE_SEQ = new AtomicInteger(0);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("同一订单被 8 个线程同时派单：只有 1 单成功，且只有一个骑手被加单")
    void concurrentAssignShouldHaveExactlyOneWinner() throws Exception {
        String shopToken = login("/api/shop/auth/login",
                "{\"username\":\"shop01\",\"password\":\"123456\"}");
        String userToken = login("/api/user/auth/login",
                "{\"phone\":\"13800138000\",\"code\":\"1234\"}");
        // 清场：存量骑手全部下线，避免他们抢走候选（本用例全用手动派单，但保持环境干净）
        for (JsonNode rider : getJson("/api/shop/rider/list", shopToken)) {
            if (rider.path("status").asInt() != 3) {
                try {
                    mockMvc.perform(post("/api/shop/rider/" + rider.path("id").asLong() + "/status")
                            .header("Authorization", "Bearer " + shopToken)
                            .param("value", "3"));
                } catch (Exception ignored) {
                    // 有单下不掉，预期内
                }
            }
        }

        // 准备 8 位骑手，每人 0 单；同一张订单、同一个配送任务
        int riders = THREADS;
        long[] riderIds = new long[riders];
        for (int i = 0; i < riders; i++) {
            riderIds[i] = createRider(shopToken, "并发骑手" + i, nextPhone());
        }
        long orderId = createPaidOrder(userToken);
        mockMvc.perform(post("/api/shop/delivery/task/" + orderId)
                        .header("Authorization", "Bearer " + shopToken))
                .andExpect(jsonPath("$.code").value(200));

        // 真并发：8 个线程同毫秒起跑，各派给不同骑手
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(riders);
        List<String> outcomes = Collections.synchronizedList(new ArrayList<>());
        AtomicInteger success = new AtomicInteger(0);

        for (int i = 0; i < riders; i++) {
            final long riderId = riderIds[i];
            new Thread(() -> {
                try {
                    start.await();
                    Map<String, Object> body = new LinkedHashMap<>();
                    body.put("orderId", orderId);
                    body.put("riderId", riderId);
                    MvcResult result = mockMvc.perform(post("/api/shop/delivery/assign")
                                    .header("Authorization", "Bearer " + shopToken)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(objectMapper.writeValueAsString(body)))
                            .andReturn();
                    JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
                    int code = json.path("code").asInt();
                    if (code == 200) {
                        success.incrementAndGet();
                    } else {
                        outcomes.add("rider=" + riderId + " code=" + code + " msg=" + json.path("msg").asText());
                    }
                } catch (Exception e) {
                    outcomes.add("异常 " + e.getClass().getSimpleName() + ": " + e.getMessage());
                } finally {
                    done.countDown();
                }
            }).start();
        }

        start.countDown();
        assertTrue(done.await(120, TimeUnit.SECONDS), "并发派单应在 120 秒内全部返回");

        assertEquals(1, success.get(),
                "同一订单只能有 1 次派单成功，实际 " + success.get() + " 次；失败明细："
                        + (outcomes.isEmpty() ? "无" : outcomes.subList(0, Math.min(5, outcomes.size()))));

        // 关键副作用一：这单已经不在待派列表里了（说明状态被推走，且只推了一次）
        assertFalse(stillPending(orderId, shopToken),
                "派单成功后该订单不应还留在待派列表里");

        // 关键副作用二：只有一个骑手被加单，其余 7 人仍是 0 单。
        // —— 这是本用例最要紧的断言。失败方如果不回滚它占的运力，
        //    这里会出现「7 个骑手各背着 1 单但没有任何单可送」，而系统再也派不出新单。
        int ridersWithLoad = 0;
        long winnerRiderId = -1L;
        for (long riderId : riderIds) {
            int current = riderNode(shopToken, riderId).path("currentOrders").asInt();
            if (current > 0) {
                ridersWithLoad++;
                winnerRiderId = riderId;
                assertEquals(1, current, "中签骑手应当正好背着 1 单");

                // 赢家的状态被推到配送中，且这单确实挂在他名下
                assertEquals(2, riderNode(shopToken, riderId).path("status").asInt(),
                        "中签骑手的状态应变为配送中(2)");
                assertEquals(riderId, riderIdOfOrder(orderId, shopToken),
                        "任务上的骑手必须就是被加单的那个，否则运力与任务对不上了");
            }
        }
        assertEquals(1, ridersWithLoad,
                "并发派单后只应有 1 个骑手被加单，实际 " + ridersWithLoad + " 个骑手被占用了运力"
                        + "（失败方没有回滚它占的那一格运力就会这样）");
        assertTrue(winnerRiderId > 0, "必须有一个中签骑手");
    }

    // ==================================================================
    // 辅助方法
    // ==================================================================

    private String nextPhone() {
        int seq = PHONE_SEQ.incrementAndGet();
        long tail = (System.currentTimeMillis() % 100000L) * 100L + seq % 100L;
        return String.format("139%08d", tail);
    }

    private boolean contains(long[] values, long target) {
        for (long value : values) {
            if (value == target) {
                return true;
            }
        }
        return false;
    }

    private long createRider(String token, String name, String phone) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("phone", phone);
        MvcResult result = mockMvc.perform(post("/api/shop/rider")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).at("/data/id").asLong();
    }

    private long createPaidOrder(String userToken) throws Exception {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("dishId", DISH_ID);
        item.put("number", 1);
        List<Map<String, Object>> items = new ArrayList<>();
        items.add(item);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", items);
        body.put("idempotencyKey", "delivery-conc-" + java.util.UUID.randomUUID());

        MvcResult submit = mockMvc.perform(post("/api/user/order/submit")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        long orderId = ((Number) JsonPath.read(submit.getResponse().getContentAsString(),
                "$.data.orderId")).longValue();
        mockMvc.perform(post("/api/user/order/" + orderId + "/pay")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(jsonPath("$.code").value(200));
        return orderId;
    }

    /**
     * 派单成功后它已经不在待派列表里了，所以这里改用轨迹接口回读 ——
     * 轨迹接口也返回任务所在订单的状态信息，且对已派单的任务同样可用。
     */
    private boolean stillPending(long orderId, String token) throws Exception {
        for (JsonNode task : getJson("/api/shop/delivery/pending", token)) {
            if (task.path("orderId").asLong() == orderId) {
                return true;
            }
        }
        return false;
    }

    /** 从轨迹接口读出这单当前挂在哪个骑手名下。 */
    private long riderIdOfOrder(long orderId, String token) throws Exception {
        JsonNode track = getJson("/api/shop/delivery/" + orderId + "/track", token);
        return track.path("riderId").asLong();
    }

    private JsonNode riderNode(String token, long riderId) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/shop/rider/" + riderId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private JsonNode getJson(String url, String token) throws Exception {
        MvcResult result = mockMvc.perform(get(url).header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private String login(String url, String body) throws Exception {
        MvcResult result = mockMvc.perform(post(url)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.token");
    }
}
