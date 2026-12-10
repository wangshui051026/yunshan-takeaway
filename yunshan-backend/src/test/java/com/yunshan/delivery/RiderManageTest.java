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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * 骑手管理（配送模块）：手机号唯一、有单不能删、上下线、可接单筛选、排行排序。
 *
 * <p><b>每条用例都在验一条会真实出事的规则</b>，不是为了凑覆盖率：
 * <ul>
 *   <li>手机号重复 → 催单电话永远打到同一个人手上；</li>
 *   <li>有在手单被删掉 → 那几单的 rider_id 指向不存在的行，配送页显示「骑手：空」；</li>
 *   <li>带着单下线 → 单没人送，而且系统认为「在线时领的」，催单逻辑找不到人；</li>
 *   <li>可接单列表把离线 / 满单的人列进去 → 派单下拉框能选，选了就报错；</li>
 *   <li>排行顺序错 → 骑手照着榜单争，第 3 名和第 4 名来回跳会直接把激励做废。</li>
 * </ul>
 *
 * <p><b>用例自己造骑手、自己造订单</b>，不依赖种子数据里的骑手：
 * 换一个演示库也不会红一片。手机号用 {@code 139 + 时间戳后 8 位} 生成，
 * 保证同一分钟内多次运行不撞 {@code uk_rider_phone}。
 *
 * <p>每个用例前把<b>所有存量骑手置为离线</b>：可接单列表与自动派单都是全店范围的，
 * 不清场的话「断言派给了我造的这个骑手」会被别的在线骑手抢先，测试随机失败。
 */
@SpringBootTest
@AutoConfigureMockMvc
@com.yunshan.testsupport.CleanExtensionTables
class RiderManageTest {

    /** 演示库里已支付可用的菜品（酸梅汤，6.00 元）——下单用它最省事。 */
    private static final long DISH_ID = 17L;

    /** 手机号生成器：139 + 8 位递增序号，保证唯一且格式合法。 */
    private static final AtomicInteger PHONE_SEQ = new AtomicInteger(0);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private String shopToken;

    @Autowired
    private com.yunshan.testsupport.TestDataCleaner cleaner;

    @BeforeEach
    void setUp() throws Exception {
        cleaner.cleanExtensionTables();
        shopToken = login("/api/shop/auth/login", "{\"username\":\"shop01\",\"password\":\"123456\"}");
        // 清场：把存量骑手全部下线，让「可接单列表」与「自动派单」只看本用例造的骑手。
        // 下线可能失败（他手上有单），失败就忽略 —— 那种骑手 current_orders > 0，
        // 本用例造的骑手（0 单）在 ORDER BY current_orders 里一定排在他前面。
        JsonNode riders = getJson("/api/shop/rider/list");
        for (JsonNode rider : riders) {
            if (rider.path("status").asInt() != 3) {
                try {
                    mockMvc.perform(withToken(post("/api/shop/rider/" + rider.path("id").asLong() + "/status")
                            .param("value", "3")));
                } catch (Exception ignored) {
                    // 有单不能下线，属于预期
                }
            }
        }
    }

    @Test
    @DisplayName("新增骑手：手机号重复被拒，并说清是哪个骑手占着这个号")
    void duplicatePhoneShouldBeRejected() throws Exception {
        String phone = nextPhone();
        long firstId = createRider("张三", phone);

        // 第二次用同一个号：必须被拒，而且提示里要有原骑手的名字（否则用户只能去问开发）
        MvcResult dup = mockMvc.perform(withToken(post("/api/shop/rider"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(riderBody("李四", phone))))
                .andReturn();
        JsonNode body = objectMapper.readTree(dup.getResponse().getContentAsString());
        assertEquals(600, body.path("code").asInt(), "手机号重复必须被业务规则拒绝");
        assertTrue(body.path("msg").asText().contains("张三"),
                "提示要说清是哪个骑手占用了这个号，实际：" + body.path("msg").asText());
        assertTrue(body.path("msg").asText().contains(phone), "提示里要带出冲突的手机号");

        // 编辑成别人的号同样要被拒
        String otherPhone = nextPhone();
        long secondId = createRider("王五", otherPhone);
        MvcResult update = mockMvc.perform(withToken(put("/api/shop/rider/" + secondId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(riderBody("王五", phone))))
                .andReturn();
        assertEquals(600, objectMapper.readTree(update.getResponse().getContentAsString())
                .path("code").asInt(), "编辑成已占用的手机号也必须被拒");

        // 花名册里只应有一个用这个号的骑手（副作用断言：脏数据没有真的写进去）
        assertEquals(1, countByPhone(phone), "同一手机号不应出现两个骑手");
        assertTrue(firstId > 0);
    }

    @Test
    @DisplayName("删除骑手：手上还有单必须拒绝并说明还剩几单")
    void deleteRiderWithActiveOrderShouldBeRejected() throws Exception {
        long riderId = createRider("赵六", nextPhone());
        long orderId = createPaidOrder();
        createTask(orderId);
        assign(orderId, riderId);

        MvcResult deleteResult = mockMvc.perform(withToken(delete("/api/shop/rider/" + riderId)))
                .andReturn();
        JsonNode body = objectMapper.readTree(deleteResult.getResponse().getContentAsString());
        assertEquals(600, body.path("code").asInt(), "有在手单的骑手不能删");
        String msg = body.path("msg").asText();
        assertTrue(msg.contains("赵六"), "提示要带上骑手姓名，实际：" + msg);
        assertTrue(msg.contains("1 单"), "提示要说清还剩几单，实际：" + msg);
        assertTrue(msg.contains("送完") || msg.contains("转派"), "提示要给出下一步，实际：" + msg);

        // 副作用：人还在花名册里
        assertTrue(riderExists(riderId), "删除失败后骑手必须还在");

        // 送完之后就能删 —— 规则不是「一律不许删」
        mockMvc.perform(withToken(post("/api/shop/delivery/" + orderId + "/pickup")));
        mockMvc.perform(withToken(post("/api/shop/delivery/" + orderId + "/arrive")));
        mockMvc.perform(withToken(delete("/api/shop/rider/" + riderId)))
                .andExpect(jsonPath("$.code").value(200));
        assertFalse(riderExists(riderId), "送完单后应当可以删除");
    }

    @Test
    @DisplayName("上下线：下线置 3、上线回 1；手上有单时下线被拒")
    void statusToggleShouldWorkAndGuardActiveOrders() throws Exception {
        long riderId = createRider("孙七", nextPhone());

        // 新建默认在线
        assertEquals(1, riderStatus(riderId), "新建骑手默认应为在线空闲");

        // 下线
        mockMvc.perform(withToken(post("/api/shop/rider/" + riderId + "/status").param("value", "3")))
                .andExpect(jsonPath("$.code").value(200));
        assertEquals(3, riderStatus(riderId), "下线后 status 应为 3");

        // 再上线：手上没单，应当回到 1（空闲）而不是 2
        mockMvc.perform(withToken(post("/api/shop/rider/" + riderId + "/status").param("value", "1")))
                .andExpect(jsonPath("$.code").value(200));
        assertEquals(1, riderStatus(riderId), "没有在手单时上线应回到空闲");

        // 非法状态值必须被拒（2 配送中由派单维护，不许手动设）
        MvcResult illegal = mockMvc.perform(withToken(post("/api/shop/rider/" + riderId + "/status")
                        .param("value", "2")))
                .andReturn();
        assertEquals(400, objectMapper.readTree(illegal.getResponse().getContentAsString())
                .path("code").asInt(), "手动设「配送中」应被参数校验拒绝");

        // 有单时下线必须被拒
        long orderId = createPaidOrder();
        createTask(orderId);
        assign(orderId, riderId);
        MvcResult offline = mockMvc.perform(withToken(post("/api/shop/rider/" + riderId + "/status")
                        .param("value", "3")))
                .andReturn();
        JsonNode body = objectMapper.readTree(offline.getResponse().getContentAsString());
        assertEquals(600, body.path("code").asInt(), "手上有单不能下线");
        assertTrue(body.path("msg").asText().contains("1 单"), "提示要说清还有几单");
        assertEquals(2, riderStatus(riderId), "下线失败后状态应保持配送中");
    }

    @Test
    @DisplayName("可接单列表：离线的不出现，在线且未满 5 单的都在（含已有 1 单的）")
    void availableListShouldFilterByOnlineAndLoad() throws Exception {
        long idleRider = createRider("空闲骑手", nextPhone());
        long offlineRider = createRider("离线骑手", nextPhone());
        mockMvc.perform(withToken(post("/api/shop/rider/" + offlineRider + "/status")
                .param("value", "3"))).andExpect(jsonPath("$.code").value(200));

        List<Long> available = availableRiderIds();
        assertTrue(available.contains(idleRider), "在线且 0 单的骑手应当在可接单列表里");
        assertFalse(available.contains(offlineRider), "离线骑手不应出现在可接单列表里");

        // 给他派一单：status 变 2，但只要没满 5 单，依然可以被派（这是高峰期的关键）
        long orderId = createPaidOrder();
        createTask(orderId);
        assign(orderId, idleRider);
        assertEquals(2, riderStatus(idleRider), "接到第一单后状态应变配送中");
        assertTrue(availableRiderIds().contains(idleRider),
                "在手 1 单（未满 5）的骑手仍应可接单，否则高峰期运力用不起来");

        // 剩余容量 = 5 − 1 = 4，派单下拉框据此显示
        JsonNode rider = riderNode(idleRider);
        assertEquals(1, rider.path("currentOrders").asInt());
        assertEquals(4, rider.path("remainingCapacity").asInt());
        assertTrue(rider.path("assignable").asBoolean());
    }

    @Test
    @DisplayName("排行榜：完成单数多的排前面，名次从 1 连续编号")
    void rankShouldOrderByDoneCount() throws Exception {
        long busyRider = createRider("勤快骑手", nextPhone());
        long lazyRider = createRider("悠闲骑手", nextPhone());

        // busy 送完 2 单，lazy 送完 1 单
        deliverOneOrder(busyRider);
        deliverOneOrder(busyRider);
        deliverOneOrder(lazyRider);

        List<JsonNode> ranks = rankNodes();
        int busyIndex = indexOfRider(ranks, busyRider);
        int lazyIndex = indexOfRider(ranks, lazyRider);
        assertTrue(busyIndex >= 0, "完成 2 单的骑手必须出现在排行榜里");
        assertTrue(lazyIndex >= 0, "完成 1 单的骑手必须出现在排行榜里");
        assertTrue(busyIndex < lazyIndex,
                "完成单数多的应当排前面：勤快=" + busyIndex + " 悠闲=" + lazyIndex);

        assertEquals(2, ranks.get(busyIndex).path("doneCount").asInt(), "完成单数应为 2");
        assertEquals(1, ranks.get(lazyIndex).path("doneCount").asInt(), "完成单数应为 1");

        // 名次必须从 1 开始连续（前端直接显示，不自己算）
        for (int i = 0; i < ranks.size(); i++) {
            assertEquals(i + 1, ranks.get(i).path("rank").asInt(), "第 " + (i + 1) + " 行的名次不对");
        }
    }

    // ==================================================================
    // 辅助方法
    // ==================================================================

    private String nextPhone() {
        int seq = PHONE_SEQ.incrementAndGet();
        // 139 + 8 位：用毫秒时间戳的低 5 位拼序号，保证同 JVM 内与跨次运行都基本不撞
        long tail = (System.currentTimeMillis() % 100000L) * 100L + seq % 100L;
        return String.format("139%08d", tail);
    }

    private Map<String, Object> riderBody(String name, String phone) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("phone", phone);
        return body;
    }

    private long createRider(String name, String phone) throws Exception {
        MvcResult result = mockMvc.perform(withToken(post("/api/shop/rider"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(riderBody(name, phone))))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .at("/data/id").asLong();
    }

    /** 造一张已支付的订单（支付后状态 2 待接单），返回 orderId。 */
    private long createPaidOrder() throws Exception {
        String userToken = login("/api/user/auth/login", "{\"phone\":\"13800138000\",\"code\":\"1234\"}");
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("dishId", DISH_ID);
        item.put("number", 1);
        List<Map<String, Object>> items = new ArrayList<>();
        items.add(item);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", items);
        body.put("idempotencyKey", "delivery-test-" + java.util.UUID.randomUUID());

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

    private void createTask(long orderId) throws Exception {
        mockMvc.perform(withToken(post("/api/shop/delivery/task/" + orderId)))
                .andExpect(jsonPath("$.code").value(200));
    }

    private void assign(long orderId, long riderId) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("orderId", orderId);
        body.put("riderId", riderId);
        mockMvc.perform(withToken(post("/api/shop/delivery/assign"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(jsonPath("$.code").value(200));
    }

    /** 造一单，走完 商家接单→派单→取货→送达。 */
    private void deliverOneOrder(long riderId) throws Exception {
        long orderId = createPaidOrder();
        // 配送取货要求订单先到「已接单(3)」，否则订单侧推不动（真实流程也是先接单再派送）
        mockMvc.perform(withToken(post("/api/shop/order/" + orderId + "/accept")))
                .andExpect(jsonPath("$.code").value(200));
        createTask(orderId);
        assign(orderId, riderId);
        mockMvc.perform(withToken(post("/api/shop/delivery/" + orderId + "/pickup")))
                .andExpect(jsonPath("$.code").value(200));
        mockMvc.perform(withToken(post("/api/shop/delivery/" + orderId + "/arrive")))
                .andExpect(jsonPath("$.code").value(200));
    }

    private int riderStatus(long riderId) throws Exception {
        return riderNode(riderId).path("status").asInt();
    }

    private JsonNode riderNode(long riderId) throws Exception {
        MvcResult result = mockMvc.perform(withToken(get("/api/shop/rider/" + riderId)))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private boolean riderExists(long riderId) throws Exception {
        JsonNode riders = getJson("/api/shop/rider/list");
        for (JsonNode rider : riders) {
            if (rider.path("id").asLong() == riderId) {
                return true;
            }
        }
        return false;
    }

    private int countByPhone(String phone) throws Exception {
        JsonNode riders = getJson("/api/shop/rider/list");
        int count = 0;
        for (JsonNode rider : riders) {
            if (phone.equals(rider.path("phone").asText())) {
                count++;
            }
        }
        return count;
    }

    private List<Long> availableRiderIds() throws Exception {
        JsonNode available = getJson("/api/shop/rider/available");
        List<Long> ids = new ArrayList<>();
        for (JsonNode rider : available) {
            ids.add(rider.path("id").asLong());
        }
        return ids;
    }

    private List<JsonNode> rankNodes() throws Exception {
        JsonNode ranks = getJson("/api/shop/rider/rank");
        List<JsonNode> list = new ArrayList<>();
        for (JsonNode row : ranks) {
            list.add(row);
        }
        return list;
    }

    private int indexOfRider(List<JsonNode> ranks, long riderId) {
        for (int i = 0; i < ranks.size(); i++) {
            if (ranks.get(i).path("riderId").asLong() == riderId) {
                return i;
            }
        }
        return -1;
    }

    private JsonNode getJson(String url) throws Exception {
        MvcResult result = mockMvc.perform(withToken(get(url), shopToken))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode root = objectMapper.readTree(result.getResponse().getContentAsString());
        JsonNode data = root.path("data");
        assertNotNull(data, url + " 应返回 data");
        return data;
    }

    private MockHttpServletRequestBuilder withToken(MockHttpServletRequestBuilder builder) {
        return withToken(builder, shopToken);
    }

    private MockHttpServletRequestBuilder withToken(MockHttpServletRequestBuilder builder, String token) {
        return builder.header("Authorization", "Bearer " + token);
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
