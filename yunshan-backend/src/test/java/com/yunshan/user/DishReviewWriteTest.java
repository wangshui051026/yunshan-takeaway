package com.yunshan.user;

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

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * 顾客写评价（W5）：一遍下单→支付→接单→派送→完成的全链路，再评价。
 *
 * <p>每条用例都自己造单、自己评，订单留在库里是刻意的 —— 订单是历史记录，
 * 删测试订单反而会让「营业额口径」这类断言变得不可信。
 */
@SpringBootTest
@AutoConfigureMockMvc
@com.yunshan.testsupport.CleanExtensionTables
class DishReviewWriteTest {

    private static final long CATEGORY_DISH = 1L;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private String shopToken;
    private String userToken;

    @BeforeEach
    void setUp() throws Exception {
        shopToken = login("/api/shop/auth/login", "{\"username\":\"shop01\",\"password\":\"123456\"}");
        userToken = login("/api/user/auth/login", "{\"phone\":\"13800138000\",\"code\":\"1234\"}");
        mockMvc.perform(withToken(delete("/api/user/cart/clear"), userToken));
    }

    @Test
    @DisplayName("已完成订单能评价，评分立刻进菜品汇总")
    void writeReviewUpdatesRating() throws Exception {
        long dishId = createDish("评价测试菜");
        long orderId = completeOrder(new long[]{dishId}, new int[]{1});
        try {
            // 评之前的条数（种子库里这菜没有评价，所以应为 0）
            int before = getJson("/api/user/dish/" + dishId + "/reviews", userToken)
                    .at("/summary/reviewCount").asInt();

            submitReview(orderId, new long[]{dishId}, new int[]{5}, "味道很稳，米饭软硬刚好");

            JsonNode after = getJson("/api/user/dish/" + dishId + "/reviews", userToken);
            assertEquals(before + 1, after.at("/summary/reviewCount").asInt(), "评价条数 +1");
            assertEquals(0, new BigDecimal("5.0").compareTo(after.at("/summary/rating").decimalValue()),
                    "均分变 5.0");
            assertEquals("味道很稳，米饭软硬刚好", after.at("/list/0/content").asText());
            assertEquals(5, after.at("/list/0/rating").asInt());

            // 订单详情要翻成「已评价」，否则按钮会一直亮着
            JsonNode detail = getJson("/api/user/order/" + orderId, userToken);
            assertTrue(detail.get("reviewed").asBoolean(), "评完应标记为已评价");
            assertFalse(detail.get("reviewable").asBoolean(), "评完不该再显示去评价");
            assertEquals(1, detail.get("reviewedDishIds").size());
        } finally {
            deleteDishQuietly(dishId);
        }
    }

    @Test
    @DisplayName("重复评价被拒：同一单同一菜只能评一次")
    void duplicateReviewRejected() throws Exception {
        long dishId = createDish("重复评价菜");
        long orderId = completeOrder(new long[]{dishId}, new int[]{1});
        try {
            submitReview(orderId, new long[]{dishId}, new int[]{4}, "第一次评价");

            mockMvc.perform(withToken(post("/api/user/order/" + orderId + "/review"), userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(reviewBody(new long[]{dishId}, new int[]{5}, "第二次评价")))
                    .andExpect(jsonPath("$.code").value(600))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("已经评过了")));

            // 库里仍然只有一条
            JsonNode reviews = getJson("/api/user/dish/" + dishId + "/reviews", userToken);
            assertEquals(1, reviews.at("/summary/reviewCount").asInt(), "重复提交不能落第二行");
        } finally {
            deleteDishQuietly(dishId);
        }
    }

    @Test
    @DisplayName("未完成订单不能评；已取消也不能评")
    void unfinishedOrderRejected() throws Exception {
        long dishId = createDish("未完成测试菜");
        try {
            // 下单但不支付：状态 1 待付款
            long unpaid = submitOrder(new long[]{dishId}, new int[]{1}, "review-unpaid-" + dishId);
            mockMvc.perform(withToken(post("/api/user/order/" + unpaid + "/review"), userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(reviewBody(new long[]{dishId}, new int[]{5}, "没吃到就评")))
                    .andExpect(jsonPath("$.code").value(600))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("完成后才能评价")));

            // 取消后仍是终态，依旧不能评
            mockMvc.perform(withToken(post("/api/user/order/" + unpaid + "/cancel"), userToken))
                    .andExpect(jsonPath("$.code").value(200));
            mockMvc.perform(withToken(post("/api/user/order/" + unpaid + "/review"), userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(reviewBody(new long[]{dishId}, new int[]{5}, "取消了也评")))
                    .andExpect(jsonPath("$.code").value(600))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("已取消")));

            // 详情里也不该给入口
            JsonNode detail = getJson("/api/user/order/" + unpaid, userToken);
            assertFalse(detail.get("reviewable").asBoolean(), "取消的单不该可评");
        } finally {
            deleteDishQuietly(dishId);
        }
    }

    @Test
    @DisplayName("只能评这一单里有的菜；评分超出 1-5 被拦")
    void onlyOrderedDishesAllowed() throws Exception {
        long ordered = createDish("单内菜");
        long other = createDish("单外菜");
        long orderId = completeOrder(new long[]{ordered}, new int[]{1});
        try {
            mockMvc.perform(withToken(post("/api/user/order/" + orderId + "/review"), userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(reviewBody(new long[]{other}, new int[]{5}, "给没买的菜打分")))
                    .andExpect(jsonPath("$.code").value(400))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("只能评价这一单里有的菜")));

            mockMvc.perform(withToken(post("/api/user/order/" + orderId + "/review"), userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(reviewBody(new long[]{ordered}, new int[]{6}, "六星")))
                    .andExpect(jsonPath("$.code").value(400));
        } finally {
            deleteDishQuietly(ordered);
            deleteDishQuietly(other);
        }
    }

    @Test
    @DisplayName("越权：拿别人的订单评价被拒")
    void cannotReviewOthersOrder() throws Exception {
        long dishId = createDish("越权测试菜");
        long orderId = completeOrder(new long[]{dishId}, new int[]{1});
        try {
            // 换一个顾客登录（种子库里有 13800138001 吗？没有就注册：验证码固定 1234）
            String otherToken = login("/api/user/auth/login",
                    "{\"phone\":\"13900139000\",\"code\":\"1234\"}");

            mockMvc.perform(withToken(post("/api/user/order/" + orderId + "/review"), otherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(reviewBody(new long[]{dishId}, new int[]{1}, "恶意差评")))
                    .andExpect(jsonPath("$.code").value(403))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("无权评价他人订单")));
        } finally {
            deleteDishQuietly(dishId);
        }
    }

    @Test
    @DisplayName("一次评多道菜；不填内容给默认文案（content 是 NOT NULL）")
    void multipleItemsAndDefaultContent() throws Exception {
        long dishA = createDish("多菜评价A");
        long dishB = createDish("多菜评价B");
        long orderId = completeOrder(new long[]{dishA, dishB}, new int[]{1, 1});
        try {
            mockMvc.perform(withToken(post("/api/user/order/" + orderId + "/review"), userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(reviewBody(new long[]{dishA, dishB}, new int[]{5, 3},
                                    new String[]{"A 很好吃", "  "})))
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.written").value(2));

            JsonNode a = getJson("/api/user/dish/" + dishA + "/reviews", userToken);
            assertEquals("A 很好吃", a.at("/list/0/content").asText());

            JsonNode b = getJson("/api/user/dish/" + dishB + "/reviews", userToken);
            assertEquals("该用户没有填写评价内容", b.at("/list/0/content").asText(),
                    "空白内容要落默认话，不能在列表里留白行");
            assertEquals(3, b.at("/list/0/rating").asInt());
        } finally {
            deleteDishQuietly(dishA);
            deleteDishQuietly(dishB);
        }
    }

    @Test
    @DisplayName("全是套餐的单不能评价（套餐没有评分口径，且要给出明确指引）")
    void setmealOnlyOrderNotReviewable() throws Exception {
        long dishA = createDish("套餐评价用菜");
        long setmealId = createSetmeal("评价用套餐", new long[]{dishA});
        try {
            mockMvc.perform(withToken(post("/api/user/cart/add"), userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"setmealId\":" + setmealId + ",\"number\":1}"))
                    .andExpect(jsonPath("$.code").value(200));

            long orderId = fullLoopThroughShop(
                    "{\"setmealId\":" + setmealId + ",\"number\":1}", "review-setmeal-" + setmealId);

            JsonNode detail = getJson("/api/user/order/" + orderId, userToken);
            assertFalse(detail.get("reviewable").asBoolean(), "套餐单不该出现评价入口");

            mockMvc.perform(withToken(post("/api/user/order/" + orderId + "/review"), userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(reviewBody(new long[]{dishA}, new int[]{5}, "想给套餐里的菜打分")))
                    .andExpect(jsonPath("$.code").value(600))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("套餐不支持评价")));
        } finally {
            deleteSetmealQuietly(setmealId);
            deleteDishQuietly(dishA);
        }
    }

    // ---------------- 工具 ----------------

    private String login(String url, String body) throws Exception {
        MvcResult result = mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.token");
    }

    private MockHttpServletRequestBuilder withToken(MockHttpServletRequestBuilder builder, String token) {
        return builder.header("Authorization", "Bearer " + token);
    }

    private JsonNode getJson(String url, String token) throws Exception {
        MvcResult result = mockMvc.perform(withToken(get(url), token))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).at("/data");
    }

    private long createDish(String name) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("categoryId", CATEGORY_DISH);
        body.put("price", new BigDecimal("18.00"));
        body.put("description", "自动化测试用，用后即删");
        body.put("status", 1);
        body.put("sort", 996);
        MvcResult result = mockMvc.perform(withToken(post("/api/shop/dish"), shopToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).at("/data/id").asLong();
    }

    private long createSetmeal(String name, long[] dishIds) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("categoryId", 7);
        body.put("price", new BigDecimal("15.00"));
        body.put("description", "自动化测试用，用后即删");
        body.put("status", 1);
        List<Map<String, Object>> items = new ArrayList<>();
        for (long dishId : dishIds) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("dishId", dishId);
            item.put("copies", 1);
            items.add(item);
        }
        body.put("dishes", items);
        MvcResult result = mockMvc.perform(withToken(post("/api/shop/setmeal"), shopToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).at("/data/id").asLong();
    }

    private String reviewBody(long[] dishIds, int[] ratings, String content) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (int i = 0; i < dishIds.length; i++) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("dishId", dishIds[i]);
            item.put("rating", ratings[i]);
            item.put("content", content);
            items.add(item);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", items);
        try {
            return objectMapper.writeValueAsString(body);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private String reviewBody(long[] dishIds, int[] ratings, String[] contents) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (int i = 0; i < dishIds.length; i++) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("dishId", dishIds[i]);
            item.put("rating", ratings[i]);
            item.put("content", contents[i]);
            items.add(item);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", items);
        try {
            return objectMapper.writeValueAsString(body);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** 下标单（未支付），返回 orderId。 */
    private long submitOrder(long[] dishIds, int[] numbers, String idemKey) throws Exception {
        List<Map<String, Object>> items = new ArrayList<>();
        for (int i = 0; i < dishIds.length; i++) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("dishId", dishIds[i]);
            item.put("number", numbers[i]);
            items.add(item);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", items);
        body.put("idempotencyKey", idemKey);
        MvcResult result = mockMvc.perform(withToken(post("/api/user/order/submit"), userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).at("/data/orderId").asLong();
    }

    /** 下单 → 支付 → 接单 → 派送 → 完成，返回 orderId（status=5，可评价）。 */
    private long completeOrder(long[] dishIds, int[] numbers) throws Exception {
        long orderId = submitOrder(dishIds, numbers, "review-" + System.nanoTime());
        mockMvc.perform(withToken(post("/api/user/order/" + orderId + "/pay"), userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"payMethod\":1}"))
                .andExpect(jsonPath("$.code").value(200));
        for (String action : new String[]{"accept", "deliver", "complete"}) {
            mockMvc.perform(withToken(post("/api/shop/order/" + orderId + "/" + action), shopToken))
                    .andExpect(jsonPath("$.code").value(200));
        }
        return orderId;
    }

    /** 用一条已经加进购物车的套餐明细跑完整链路。 */
    private long fullLoopThroughShop(String itemJson, String idemKey) throws Exception {
        MvcResult submitted = mockMvc.perform(withToken(post("/api/user/order/submit"), userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[" + itemJson + "],\"idempotencyKey\":\"" + idemKey + "\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        long orderId = objectMapper.readTree(submitted.getResponse().getContentAsString())
                .at("/data/orderId").asLong();
        mockMvc.perform(withToken(post("/api/user/order/" + orderId + "/pay"), userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"payMethod\":1}"))
                .andExpect(jsonPath("$.code").value(200));
        for (String action : new String[]{"accept", "deliver", "complete"}) {
            mockMvc.perform(withToken(post("/api/shop/order/" + orderId + "/" + action), shopToken))
                    .andExpect(jsonPath("$.code").value(200));
        }
        return orderId;
    }

    private void submitReview(long orderId, long[] dishIds, int[] ratings, String content) throws Exception {
        mockMvc.perform(withToken(post("/api/user/order/" + orderId + "/review"), userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(reviewBody(dishIds, ratings, content)))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.written").value(dishIds.length));
    }

    private void deleteDishQuietly(long dishId) {
        try {
            mockMvc.perform(withToken(delete("/api/shop/dish/" + dishId), shopToken));
        } catch (Exception ignored) {
            // 清理失败不影响断言结论
        }
    }

    private void deleteSetmealQuietly(long setmealId) {
        try {
            mockMvc.perform(withToken(delete("/api/shop/setmeal/" + setmealId), shopToken));
        } catch (Exception ignored) {
            // 同上
        }
    }
}
