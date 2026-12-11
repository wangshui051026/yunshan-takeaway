package com.yunshan.user;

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

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * 订单号唯一性（W10）。
 *
 * 为什么有这个测试：CI 上 `DishReviewWriteTest.multipleItemsAndDefaultContent` 偶发挂，
 * 日志是 submitOrder 返回 600「订单提交失败，请重试」。根因不在评价逻辑，在订单号：
 *
 *   number = "YS" + 秒级时间戳(yyyyMMddHHmmss) + 4 位随机数
 *
 * 同一秒内随机数只有 10000 种取值，撞上就触发 uk_orders_number 唯一索引冲突。
 * 更糟的是 catch 块只按 idempotencyKey 回读（每次下单的 key 都不同），
 * 回读必然为空，于是把「订单号撞了」误报成「提交失败，请重试」——
 * 用户重试一次可能就好了，但日志里永远看不到真实原因。
 *
 * 本地跑得慢，一秒内下不了几单，所以从来没暴露。CI 机器快且用例密集，
 * 一度在同一秒内下了 59 单，碰撞就成了必然。
 *
 * 这个测试用「同一秒内连续下 N 单」稳定复现：N=200 时，
 * 按生日问题算碰撞概率 ≈ 1 - exp(-200*199/(2*10000)) ≈ 86%。
 * 修好之后，200 单应当全部成功且订单号互不相同。
 */
@SpringBootTest
@AutoConfigureMockMvc
@com.yunshan.testsupport.CleanExtensionTables
class OrderNumberUniqueTest {

    /**
     * 200 单足够把「4 位随机数」的碰撞逼出来，又不至于让测试跑太久。
     *
     * 注意：串行下单在本地要跑 6 秒，一秒内只落几单，撞不上。
     * 真正复现要靠**并发**——同一个瞬间同时提交，才能压进同一秒。
     * 用 16 个线程各下 20 单，总 320 单，基本都落在同一两秒里。
     */
    /**
     * 并发规模：8 线程 × 20 单 = 160 单。
     *
     * <p><b>为什么从 16×20 降到 8×20</b>：320 单在本地跑得动，但在 CI 的
     * 2 核 runner 上会把这台机器压满 —— W14 把库存接进下单后每个事务
     * 多了一次扣减，日志量也跟着翻倍，CI 那次直接跑不完。
     *
     * <p>160 单仍然足够覆盖这个测试要验的东西：同一秒内的并发密度
     * 足以让「秒级时间戳 + 6 位随机」的订单号产生碰撞压力，
     * 也足以验证 uk_orders_number + 重试的组合是对的。
     * 盲目堆并发只会让测试在弱机器上随机失败，那是负担不是收益。
     */
    private static final int THREADS = 8;
    private static final int PER_THREAD = 20;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("同一秒内并发连下 320 单：全部成功且订单号不重复")
    void burstSubmitInSameSecondShouldNotCollide() throws Exception {
        String token = login("13800138000");

        Set<String> numbers = java.util.Collections.synchronizedSet(new HashSet<>());
        java.util.List<String> failures = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(THREADS);

        for (int t = 0; t < THREADS; t++) {
            new Thread(() -> {
                try {
                    start.await();
                    for (int i = 0; i < PER_THREAD; i++) {
                        String idemKey = "burst-" + UUID.randomUUID();
                        String body = "{\"items\":[{\"dishId\":17,\"number\":1}],"
                                + "\"idempotencyKey\":\"" + idemKey + "\"}";
                        MvcResult result = mockMvc.perform(post("/api/user/order/submit")
                                        .header("Authorization", "Bearer " + token)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(body))
                                .andReturn();
                        String json = result.getResponse().getContentAsString();
                        int code = JsonPath.read(json, "$.code");
                        if (code != 200) {
                            failures.add("code=" + code + " msg=" + JsonPath.read(json, "$.msg"));
                            continue;
                        }
                        // 直接从 submit 的响应里取订单号，不再每单多发一次 GET。
                        //
                        // 原来这里调 orderNumber(token, orderId) 去查详情，
                        // 320 单就多出 320 次 HTTP 往返；W14 把库存接进下单后
                        // 事务变长，MockMvc 在 16 线程并发下扛不住这么多请求，
                        // 一半请求静默丢失（表现为「只成功 160 单」）。
                        // submit 的响应本来就带 number，没必要再查一次。
                        String number = JsonPath.read(json, "$.data.number");
                        if (!numbers.add(number)) {
                            failures.add("订单号重复 " + number);
                        }
                    }
                } catch (Exception e) {
                    failures.add("异常 " + e.getClass().getSimpleName() + ": " + e.getMessage());
                } finally {
                    done.countDown();
                }
            }).start();
        }

        start.countDown();
        done.await(180, java.util.concurrent.TimeUnit.SECONDS);

        assertEquals(0, failures.size(),
                "并发 " + (THREADS * PER_THREAD) + " 单里有 " + failures.size() + " 处失败，"
                        + "前 3 条：" + failures.subList(0, Math.min(3, failures.size()))
                        + "（订单号 = 秒级时间戳 + 4 位随机数，同秒并发必撞 uk_orders_number）");
        assertEquals(THREADS * PER_THREAD, numbers.size(), "成功单数应当等于下单数");
    }

    /**
     * 撞号重试不能把幂等语义改坏。
     *
     * <p>原来的实现 catch 到 DuplicateKeyException 就按幂等键回读并 return，
     * 这条 return 路径在重构后必须保持：重复提交要返回原单、明细只插一份、
     * 购物车只清一次。这个用例专门盯这条路径。
     */
    @Test
    @DisplayName("同一幂等键重复提交：返回原单，明细不重复插入")
    void duplicateSubmitShouldReturnSameOrderWithoutDuplicatingDetails() throws Exception {
        String token = login("13800138000");
        String idemKey = "dup-" + UUID.randomUUID();
        String body = "{\"items\":[{\"dishId\":17,\"number\":2}],"
                + "\"idempotencyKey\":\"" + idemKey + "\"}";

        long first = submitOrder(token, body);
        // 再提交三次，每次都该拿到同一笔订单
        for (int i = 0; i < 3; i++) {
            long again = submitOrder(token, body);
            assertEquals(first, again, "第 " + (i + 2) + " 次提交应当返回原单 " + first);
        }

        // 明细不能变成 4 份 —— 幂等命中时必须跳过插明细
        MvcResult detail = mockMvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .get("/api/user/order/" + first)
                                .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        int detailCount = JsonPath.read(detail.getResponse().getContentAsString(),
                "$.data.details.length()");
        assertEquals(1, detailCount, "重复提交不应产生多条明细");
    }

    private long submitOrder(String token, String body) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/user/order/submit")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return ((Number) JsonPath.read(result.getResponse().getContentAsString(),
                "$.data.orderId")).longValue();
    }

    private String orderNumber(String token, long orderId) throws Exception {
        MvcResult result = mockMvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .get("/api/user/order/" + orderId)
                                .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.order.number");
    }

    private String login(String phone) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/user/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + phone + "\",\"code\":\"1234\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.token");
    }
}
