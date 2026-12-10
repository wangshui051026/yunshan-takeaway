package com.yunshan.delivery;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * 配送任务（配送模块）：建任务、自动派单挑最闲的、手动派单、取货、送达的计数联动、重复送达。
 *
 * <p><b>最要紧的两条断言是「副作用」而不是「接口返回 200」</b>：
 * <ol>
 *   <li>自动派单要派给<b>在手单数最少</b>的那一个。只断言「派成功了」查不出
 *       「永远派给 id 最小的」这种逻辑错误 —— 那正是最容易写出来的 bug；</li>
 *   <li>送达要真的把骑手在手数 −1、累计 +1。这两个数直接决定骑手的绩效与派单下限，
 *       错一次就会连锁错一整天（他永远显示满单 → 永远派不出新单）。</li>
 * </ol>
 *
 * <p>每个用例前把存量骑手全部下线：自动派单是全店范围的，
 * 不清场的话「断言派给了我造的这个骑手」会被种子骑手抢先，测试随机红。
 */
@SpringBootTest
@AutoConfigureMockMvc
@com.yunshan.testsupport.CleanExtensionTables
class DeliveryTaskTest {

    private static final long DISH_ID = 17L;

    private static final AtomicInteger PHONE_SEQ = new AtomicInteger(0);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private String shopToken;
    private String userToken;

    @Autowired
    private com.yunshan.testsupport.TestDataCleaner cleaner;

    @BeforeEach
    void setUp() throws Exception {
        // 清空配送相关表：全量跑时前一个测试派的单会干扰后一个测试的
        // 「自动派单挑在手最少骑手」断言。单独跑时不需要，但加上没有坏处。
        cleaner.cleanExtensionTables();
        shopToken = login("/api/shop/auth/login", "{\"username\":\"shop01\",\"password\":\"123456\"}");
        userToken = login("/api/user/auth/login", "{\"phone\":\"13800138000\",\"code\":\"1234\"}");
        // 清场：存量骑手全部下线（有单的下不掉，忽略即可 —— 他们在手数 > 0，不会抢过 0 单的新骑手）
        JsonNode riders = getJson("/api/shop/rider/list");
        for (JsonNode rider : riders) {
            if (rider.path("status").asInt() != 3) {
                try {
                    mockMvc.perform(withToken(post("/api/shop/rider/" + rider.path("id").asLong() + "/status")
                            .param("value", "3")));
                } catch (Exception ignored) {
                    // 预期内
                }
            }
        }
    }

    @Test
    @DisplayName("创建配送任务：一单只有一个任务，重复创建返回原任务而不是新建")
    void createTaskShouldBeIdempotent() throws Exception {
        long orderId = createPaidOrder();

        MvcResult first = mockMvc.perform(withToken(post("/api/shop/delivery/task/" + orderId)))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode firstData = objectMapper.readTree(first.getResponse().getContentAsString()).path("data");
        long firstTaskId = firstData.path("id").asLong();

        assertEquals(1, firstData.path("status").asInt(), "新建任务应为待派单");
        assertEquals(orderId, firstData.path("orderId").asLong());
        assertEquals("待派单", firstData.path("statusText").asText());
        assertTrue(firstData.path("riderId").isMissingNode() || firstData.path("riderId").isNull(),
                "待派单的任务不应有骑手");

        // 再建一次：幂等，返回同一个任务
        MvcResult again = mockMvc.perform(withToken(post("/api/shop/delivery/task/" + orderId)))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        long againTaskId = objectMapper.readTree(again.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        assertEquals(firstTaskId, againTaskId, "重复创建必须返回原任务（uk_delivery_order 兜住）");

        // 副作用：待派列表里只有这一条，说明没有插出第二个任务
        assertEquals(1, countPendingByOrder(orderId), "同一订单在待派列表里只应出现一次");
    }

    @Test
    @DisplayName("自动派单：派给在线且在手单数最少的骑手，并把他的在手数 +1")
    void autoAssignShouldPickLeastLoadedRider() throws Exception {
        long busyRider = createRider("忙骑手", nextPhone());
        long idleRider = createRider("闲骑手", nextPhone());

        // 先让忙骑手背上 2 单（手动派，绕开自动派单的挑人逻辑）
        assignManually(newTaskOrder(), busyRider);
        assignManually(newTaskOrder(), busyRider);
        assertEquals(2, riderNode(busyRider).path("currentOrders").asInt());

        // 新单走自动派单：应当挑 0 单的闲骑手，而不是 id 更小的忙骑手
        long orderId = newTaskOrder();
        MvcResult assigned = mockMvc.perform(withToken(post("/api/shop/delivery/" + orderId + "/auto-assign")))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode data = objectMapper.readTree(assigned.getResponse().getContentAsString()).path("data");

        assertEquals(2, data.path("status").asInt(), "派单后任务状态应为已派(2)");
        assertEquals(idleRider, data.path("riderId").asLong(),
                "自动派单必须挑在手单数最少的骑手，不能因为 id 小就派给忙的那个");
        assertEquals("闲骑手", data.path("riderName").asText());
        assertFalse(data.path("assignTime").isMissingNode() || data.path("assignTime").isNull(),
                "派单必须写 assign_time，否则平均时长统计会缺行");

        // 副作用：闲骑手在手数 0 → 1，忙骑手保持 2
        assertEquals(1, riderNode(idleRider).path("currentOrders").asInt());
        assertEquals(2, riderNode(busyRider).path("currentOrders").asInt());
        // 派到单的骑手状态应变配送中
        assertEquals(2, riderNode(idleRider).path("status").asInt());
    }

    @Test
    @DisplayName("手动派单：指定骑手生效；离线骑手、已满 5 单的骑手都被拒")
    void manualAssignShouldRespectRiderStatusAndLoad() throws Exception {
        long riderId = createRider("手动骑手", nextPhone());
        long orderId = newTaskOrder();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("orderId", orderId);
        body.put("riderId", riderId);
        MvcResult result = mockMvc.perform(withToken(post("/api/shop/delivery/assign"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode data = objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
        assertEquals(riderId, data.path("riderId").asLong(), "手动派单要派给指定的那个人");
        assertEquals(1, riderNode(riderId).path("currentOrders").asInt(), "指定骑手的在手数要 +1");

        // 离线骑手不能派
        long offlineRider = createRider("离线骑手", nextPhone());
        mockMvc.perform(withToken(post("/api/shop/rider/" + offlineRider + "/status").param("value", "3")))
                .andExpect(jsonPath("$.code").value(200));
        Map<String, Object> toOffline = new LinkedHashMap<>();
        toOffline.put("orderId", newTaskOrder());
        toOffline.put("riderId", offlineRider);
        MvcResult offlineResult = mockMvc.perform(withToken(post("/api/shop/delivery/assign"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(toOffline)))
                .andReturn();
        JsonNode offlineBody = objectMapper.readTree(offlineResult.getResponse().getContentAsString());
        assertEquals(600, offlineBody.path("code").asInt(), "离线骑手不能被派单");
        assertTrue(offlineBody.path("msg").asText().contains("离线"),
                "提示要说清是离线状态，实际：" + offlineBody.path("msg").asText());

        // 已经 5 单的骑手不能派
        long fullRider = createRider("满单骑手", nextPhone());
        for (int i = 0; i < 5; i++) {
            assignManually(newTaskOrder(), fullRider);
        }
        assertEquals(5, riderNode(fullRider).path("currentOrders").asInt());
        Map<String, Object> toFull = new LinkedHashMap<>();
        toFull.put("orderId", newTaskOrder());
        toFull.put("riderId", fullRider);
        MvcResult fullResult = mockMvc.perform(withToken(post("/api/shop/delivery/assign"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(toFull)))
                .andReturn();
        JsonNode fullBody = objectMapper.readTree(fullResult.getResponse().getContentAsString());
        assertEquals(600, fullBody.path("code").asInt(), "满 5 单的骑手不能再接");
        assertTrue(fullBody.path("msg").asText().contains("5"),
                "提示要说清上限是 5 单，实际：" + fullBody.path("msg").asText());
        assertEquals(5, riderNode(fullRider).path("currentOrders").asInt(),
                "被拒之后他的在手数不能变");
    }

    @Test
    @DisplayName("取货：任务 2→3，订单 3→4；待派单不能取货")
    void pickupShouldAdvanceTaskAndOrder() throws Exception {
        long riderId = createRider("取货骑手", nextPhone());
        long orderId = createPaidOrder();
        // 订单先被商家接单（2→3），配送任务的取货对应订单 3→4
        mockMvc.perform(withToken(post("/api/shop/order/" + orderId + "/accept")))
                .andExpect(jsonPath("$.code").value(200));
        createTask(orderId);
        assignManually(orderId, riderId);

        MvcResult pickup = mockMvc.perform(withToken(post("/api/shop/delivery/" + orderId + "/pickup")))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode data = objectMapper.readTree(pickup.getResponse().getContentAsString()).path("data");
        assertEquals(3, data.path("status").asInt(), "取货后任务状态应为已取货(3)");
        assertFalse(data.path("pickupTime").isMissingNode() || data.path("pickupTime").isNull(),
                "取货必须写 pickup_time");
        assertEquals(4, orderStatus(orderId), "取货后订单应推进到派送中(4)");

        // 还没派单的任务不能取货
        long pendingOrder = newTaskOrder();
        MvcResult tooEarly = mockMvc.perform(withToken(post("/api/shop/delivery/" + pendingOrder + "/pickup")))
                .andReturn();
        JsonNode earlyBody = objectMapper.readTree(tooEarly.getResponse().getContentAsString());
        assertEquals(600, earlyBody.path("code").asInt(), "待派单的任务不能取货");
        assertTrue(earlyBody.path("msg").asText().contains("派"),
                "提示要说明还没派单，实际：" + earlyBody.path("msg").asText());
    }

    @Test
    @DisplayName("送达：骑手在手数 -1、累计完成 +1，订单推进到已完成")
    void arriveShouldDecreaseLoadAndIncreaseTotal() throws Exception {
        long riderId = createRider("送达骑手", nextPhone());
        long orderId = createPaidOrder();
        mockMvc.perform(withToken(post("/api/shop/order/" + orderId + "/accept")))
                .andExpect(jsonPath("$.code").value(200));
        createTask(orderId);
        assignManually(orderId, riderId);

        int beforeCurrent = riderNode(riderId).path("currentOrders").asInt();
        int beforeTotal = riderNode(riderId).path("totalOrders").asInt();
        assertEquals(1, beforeCurrent, "派单后在手数应为 1");
        assertEquals(0, beforeTotal, "新骑手累计完成数应为 0");

        mockMvc.perform(withToken(post("/api/shop/delivery/" + orderId + "/pickup")))
                .andExpect(jsonPath("$.code").value(200));
        MvcResult arrive = mockMvc.perform(withToken(post("/api/shop/delivery/" + orderId + "/arrive")))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode data = objectMapper.readTree(arrive.getResponse().getContentAsString()).path("data");
        assertEquals(4, data.path("status").asInt(), "送达后任务状态应为已送达(4)");
        assertFalse(data.path("arriveTime").isMissingNode() || data.path("arriveTime").isNull(),
                "送达必须写 arrive_time，否则平均时长统计缺行");

        // 关键副作用：两个计数
        JsonNode rider = riderNode(riderId);
        assertEquals(0, rider.path("currentOrders").asInt(), "送达后在手数应 −1 回到 0");
        assertEquals(1, rider.path("totalOrders").asInt(), "送达后累计完成数应 +1");
        assertEquals(1, rider.path("todayDone").asInt(), "今日完成数应为 1");
        // 手上没单了，状态自动回到空闲（否则派单页会一直显示「配送中」）
        assertEquals(1, rider.path("status").asInt(), "没单的骑手应自动回到空闲");
        // 订单也要推进到已完成
        assertEquals(5, orderStatus(orderId), "送达后订单应推进到已完成(5)");
    }

    @Test
    @DisplayName("重复送达被拒，且骑手两个计数不会被重复加")
    void duplicateArriveShouldBeRejectedWithoutDoubleCounting() throws Exception {
        long riderId = createRider("重复送达骑手", nextPhone());
        long orderId = createPaidOrder();
        mockMvc.perform(withToken(post("/api/shop/order/" + orderId + "/accept")))
                .andExpect(jsonPath("$.code").value(200));
        createTask(orderId);
        assignManually(orderId, riderId);
        mockMvc.perform(withToken(post("/api/shop/delivery/" + orderId + "/pickup")))
                .andExpect(jsonPath("$.code").value(200));
        mockMvc.perform(withToken(post("/api/shop/delivery/" + orderId + "/arrive")))
                .andExpect(jsonPath("$.code").value(200));

        JsonNode afterFirst = riderNode(riderId);
        assertEquals(0, afterFirst.path("currentOrders").asInt());
        assertEquals(1, afterFirst.path("totalOrders").asInt());

        // 第二次送达：必须被拒
        MvcResult second = mockMvc.perform(withToken(post("/api/shop/delivery/" + orderId + "/arrive")))
                .andReturn();
        JsonNode body = objectMapper.readTree(second.getResponse().getContentAsString());
        assertEquals(600, body.path("code").asInt(), "重复送达必须被业务规则拒绝");
        assertTrue(body.path("msg").asText().contains("已经送达"),
                "提示要说明这单已经送达过了，实际：" + body.path("msg").asText());

        // 关键副作用：完成数不能被加第二次（这是绩效与工资，重复计是真实损失）
        JsonNode afterSecond = riderNode(riderId);
        assertEquals(0, afterSecond.path("currentOrders").asInt(), "在手数不能被减成负数");
        assertEquals(1, afterSecond.path("totalOrders").asInt(),
                "重复送达绝不能把累计完成数加成 2");
    }

    // ==================================================================
    // 辅助方法
    // ==================================================================

    private String nextPhone() {
        int seq = PHONE_SEQ.incrementAndGet();
        long tail = (System.currentTimeMillis() % 100000L) * 100L + seq % 100L;
        return String.format("139%08d", tail);
    }

    private long createRider(String name, String phone) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("phone", phone);
        MvcResult result = mockMvc.perform(withToken(post("/api/shop/rider"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).at("/data/id").asLong();
    }

    /** 造一张已支付订单（状态 2 待接单）。 */
    private long createPaidOrder() throws Exception {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("dishId", DISH_ID);
        item.put("number", 1);
        List<Map<String, Object>> items = new ArrayList<>();
        items.add(item);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", items);
        body.put("idempotencyKey", "delivery-task-" + java.util.UUID.randomUUID());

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

    /** 建一张已支付订单并顺带创建配送任务，返回 orderId。 */
    private long newTaskOrder() throws Exception {
        long orderId = createPaidOrder();
        createTask(orderId);
        return orderId;
    }

    /** 只为某订单补建配送任务（幂等，已有则返回原任务）。 */
    private void createTask(long orderId) throws Exception {
        mockMvc.perform(withToken(post("/api/shop/delivery/task/" + orderId)))
                .andExpect(jsonPath("$.code").value(200));
    }

    private void assignManually(long orderId, long riderId) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("orderId", orderId);
        body.put("riderId", riderId);
        mockMvc.perform(withToken(post("/api/shop/delivery/assign"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(jsonPath("$.code").value(200));
    }

    private int orderStatus(long orderId) throws Exception {
        MvcResult result = mockMvc.perform(withToken(get("/api/shop/order/" + orderId)))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .at("/data/order/status").asInt();
    }

    private JsonNode riderNode(long riderId) throws Exception {
        MvcResult result = mockMvc.perform(withToken(get("/api/shop/rider/" + riderId)))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private int countPendingByOrder(long orderId) throws Exception {
        JsonNode pending = getJson("/api/shop/delivery/pending");
        int count = 0;
        for (JsonNode task : pending) {
            if (task.path("orderId").asLong() == orderId) {
                count++;
            }
        }
        return count;
    }

    private JsonNode getJson(String url) throws Exception {
        MvcResult result = mockMvc.perform(withToken(get(url)))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode data = objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
        assertNotNull(data, url + " 应返回 data");
        return data;
    }

    private MockHttpServletRequestBuilder withToken(MockHttpServletRequestBuilder builder) {
        return builder.header("Authorization", "Bearer " + shopToken);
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
