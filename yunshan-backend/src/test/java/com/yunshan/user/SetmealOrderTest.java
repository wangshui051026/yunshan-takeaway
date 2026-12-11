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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * 套餐下单链路（W5）：加购合并键、下单落 setmeal_id、金额重算、套餐不收口味、菜单拼接。
 *
 * <p>这些用例覆盖的是「套餐进购物车之后」的那一段 —— 也是这次改动最容易把
 * 既有菜品链路弄坏的地方（CartService 的合并键、UserOrderService 的分支取价）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@com.yunshan.testsupport.CleanExtensionTables
class SetmealOrderTest {

    private static final long CATEGORY_SETMEAL = 7L;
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
    @DisplayName("加购：同套餐再点一次是合并数量，不是插新行")
    void cartMergesBySetmeal() throws Exception {
        long dishA = createDish("合并测试菜", "9.00");
        long setmealId = 0;
        try {
            setmealId = createSetmeal("合并测试餐", "7.00", new long[]{dishA}, new int[]{1});

            mockMvc.perform(addCart("{\"setmealId\":" + setmealId + ",\"number\":1}"))
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.number").value(1))
                    .andExpect(jsonPath("$.data.setmealId").value(setmealId));
            mockMvc.perform(addCart("{\"setmealId\":" + setmealId + ",\"number\":2}"))
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.number").value(3));

            JsonNode cart = getJson("/api/user/cart/list", userToken);
            assertEquals(1, cart.get("items").size(), "同套餐应合并成一行，而不是两行");
            assertEquals(3, cart.get("items").get(0).get("number").asInt());
            assertEquals(0, new BigDecimal("21.00")
                    .compareTo(cart.get("totalAmount").decimalValue()), "7 元 × 3 份");
        } finally {
            deleteSetmealQuietly(setmealId);
            deleteDishQuietly(dishA);
        }
    }

    @Test
    @DisplayName("加购：菜品与套餐不互相污染（同一单里两行都在，各自的 flavor 规则生效）")
    void cartKeepsDishAndSetmealSeparate() throws Exception {
        long dishA = createDish("共存测试菜", "15.00");
        long setmealId = 0;
        try {
            setmealId = createSetmeal("共存测试餐", "12.00", new long[]{dishA}, new int[]{1});

            mockMvc.perform(addCart("{\"setmealId\":" + setmealId + ",\"number\":1}"))
                    .andExpect(jsonPath("$.code").value(200));
            mockMvc.perform(addCart("{\"dishId\":" + dishA + ",\"number\":2}"))
                    .andExpect(jsonPath("$.code").value(200));

            JsonNode cart = getJson("/api/user/cart/list", userToken);
            assertEquals(2, cart.get("items").size(), "套餐与菜品是两行");
            assertEquals(0, new BigDecimal("42.00").compareTo(cart.get("totalAmount").decimalValue()),
                    "12 + 15×2 = 42");
        } finally {
            deleteSetmealQuietly(setmealId);
            deleteDishQuietly(dishA);
        }
    }

    @Test
    @DisplayName("加购边界：两个 id 都传 / 都不传都拒绝")
    void cartRejectsAmbiguousItems() throws Exception {
        long dishA = createDish("歧义测试菜", "10.00");
        long setmealId = 0;
        try {
            setmealId = createSetmeal("歧义测试餐", "8.00", new long[]{dishA}, new int[]{1});

            mockMvc.perform(addCart("{\"dishId\":" + dishA + ",\"setmealId\":" + setmealId + ",\"number\":1}"))
                    .andExpect(jsonPath("$.code").value(400))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("菜品或套餐")));

            mockMvc.perform(addCart("{\"number\":1}"))
                    .andExpect(jsonPath("$.code").value(400))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("菜品或套餐")));
        } finally {
            deleteSetmealQuietly(setmealId);
            deleteDishQuietly(dishA);
        }
    }

    @Test
    @DisplayName("下单：落 setmeal_id、dish_id 为 null、flavor 为 null、金额按套餐价算")
    void submitPersistsSetmealDetail() throws Exception {
        long dishA = createDish("下单测试菜", "20.00");
        long setmealId = 0;
        try {
            setmealId = createSetmeal("下单测试餐", "18.00", new long[]{dishA}, new int[]{2});

            MvcResult submitted = mockMvc.perform(withToken(post("/api/user/order/submit"), userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"items\":[{\"setmealId\":" + setmealId + ",\"number\":2}],"
                                    + "\"idempotencyKey\":\"setmeal-sub-" + setmealId + "\"}"))
                    .andExpect(jsonPath("$.code").value(200))
                    .andReturn();
            JsonNode data = objectMapper.readTree(submitted.getResponse().getContentAsString()).at("/data");
            long orderId = data.get("orderId").asLong();
            assertEquals(0, new BigDecimal("36.00").compareTo(data.get("amount").decimalValue()),
                    "套餐价 18 × 2 份，不能按内含菜品合计 20×2×2=80 算");

            JsonNode detail = getJson("/api/user/order/" + orderId, userToken);
            JsonNode line = detail.get("details").get(0);
            assertEquals(setmealId, line.get("setmealId").asLong());
            assertTrue(line.get("dishId") == null || line.get("dishId").isNull(), "套餐行的 dish_id 必须为空");
            assertTrue(line.get("flavor") == null || line.get("flavor").isNull(), "套餐不带口味");
            assertEquals("下单测试餐", line.get("name").asText());

            // 收拾：取消订单后套餐才能删
            mockMvc.perform(withToken(post("/api/user/order/" + orderId + "/cancel"), userToken))
                    .andExpect(jsonPath("$.code").value(200));
        } finally {
            deleteSetmealQuietly(setmealId);
            deleteDishQuietly(dishA);
        }
    }

    @Test
    @DisplayName("下单：套餐传口味被拒（说明前端把它当菜传了，不能静默丢）")
    void submitRejectsFlavorOnSetmeal() throws Exception {
        long dishA = createDish("口味测试菜", "10.00");
        long setmealId = 0;
        try {
            setmealId = createSetmeal("口味测试餐", "9.00", new long[]{dishA}, new int[]{1});

            mockMvc.perform(withToken(post("/api/user/order/submit"), userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"items\":[{\"setmealId\":" + setmealId
                                    + ",\"number\":1,\"flavor\":\"微辣\"}],"
                                    + "\"idempotencyKey\":\"setmeal-flavor-" + setmealId + "\"}"))
                    .andExpect(jsonPath("$.code").value(400))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("不支持单独指定口味")));
        } finally {
            deleteSetmealQuietly(setmealId);
            deleteDishQuietly(dishA);
        }
    }

    @Test
    @DisplayName("下单：停售套餐被拦；一条明细同时给 dishId 和 setmealId 也被拦")
    void submitGuards() throws Exception {
        long dishA = createDish("拦截测试菜", "10.00");
        long setmealId = 0;
        try {
            setmealId = createSetmeal("拦截测试餐", "9.00", new long[]{dishA}, new int[]{1});

            mockMvc.perform(withToken(post("/api/shop/setmeal/" + setmealId + "/status?value=0"), shopToken))
                    .andExpect(jsonPath("$.code").value(200));

            mockMvc.perform(withToken(post("/api/user/order/submit"), userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"items\":[{\"setmealId\":" + setmealId + ",\"number\":1}],"
                                    + "\"idempotencyKey\":\"setmeal-off-" + setmealId + "\"}"))
                    .andExpect(jsonPath("$.code").value(600))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("已停售")));

            mockMvc.perform(withToken(post("/api/shop/setmeal/" + setmealId + "/status?value=1"), shopToken))
                    .andExpect(jsonPath("$.code").value(200));

            mockMvc.perform(withToken(post("/api/user/order/submit"), userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"items\":[{\"dishId\":" + dishA + ",\"setmealId\":" + setmealId
                                    + ",\"number\":1}],"
                                    + "\"idempotencyKey\":\"setmeal-both-" + setmealId + "\"}"))
                    .andExpect(jsonPath("$.code").value(400))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("不能同时是菜品和套餐")));
        } finally {
            deleteSetmealQuietly(setmealId);
            deleteDishQuietly(dishA);
        }
    }

    @Test
    @DisplayName("菜单：套餐分类与菜品分类同数组返回，套餐在 setmeals 里且带 dishKinds")
    void menuCarriesBothTypes() throws Exception {
        long dishA = createDish("菜单测试菜", "30.00");
        long dishB = createDish("菜单测试菜B", "5.00");
        long setmealId = 0;
        try {
            // 菜 30 + 菜 5×2 = 40，套餐价 28
            setmealId = createSetmeal("菜单测试餐", "28.00", new long[]{dishA, dishB}, new int[]{1, 2});

            JsonNode menu = getJson("/api/user/dish/menu", userToken);
            JsonNode setmealCategory = null;
            JsonNode setmealNode = null;
            for (JsonNode category : menu) {
                assertEquals(category.get("type").asInt() == 1 || category.get("type").asInt() == 2, true,
                        "分类 type 只能是 1 或 2");
                // 两个数组永远非 null：前端按 type 画卡片，不需要判空
                assertTrue(category.get("dishes") != null && !category.get("dishes").isNull());
                assertTrue(category.get("setmeals") != null && !category.get("setmeals").isNull());

                for (JsonNode setmeal : category.get("setmeals")) {
                    if (setmeal.get("id").asLong() == setmealId) {
                        setmealCategory = category;
                        setmealNode = setmeal;
                    }
                }
            }

            assertTrue(setmealNode != null, "新建的套餐应出现在菜单里");
            assertEquals(2, setmealCategory.get("type").asInt(), "套餐必须挂在 type=2 的分类下");
            assertEquals(2, setmealNode.get("dishKinds").asInt(), "菜单要带「含几件」供卡片角标");
            assertEquals(0, new BigDecimal("40.00")
                    .compareTo(setmealNode.get("originalPrice").decimalValue()), "菜单也带原价，详情页可复用");
            assertEquals(0, new BigDecimal("12.00")
                    .compareTo(setmealNode.get("discount").decimalValue()), "省 12");
            // 菜单只给名称与份数，不给图片与单价（省流量，详情再查）
            assertEquals("菜单测试菜B", setmealNode.get("dishes").get(1).get("name").asText());
        } finally {
            deleteSetmealQuietly(setmealId);
            deleteDishQuietly(dishA);
            deleteDishQuietly(dishB);
        }
    }

    @Test
    @DisplayName("详情：套餐详情补图片与单价；不存在返 404")
    void setmealDetail() throws Exception {
        long dishA = createDish("详情测试菜", "16.00");
        long setmealId = 0;
        try {
            setmealId = createSetmeal("详情测试餐", "14.00", new long[]{dishA}, new int[]{1});

            JsonNode detail = getJson("/api/user/setmeal/" + setmealId, userToken);
            assertEquals("详情测试餐", detail.get("name").asText());
            assertEquals(0, new BigDecimal("16.00")
                    .compareTo(detail.get("originalPrice").decimalValue()));
            assertEquals(0, new BigDecimal("2.00").compareTo(detail.get("discount").decimalValue()));
            assertEquals(0, new BigDecimal("16.00")
                    .compareTo(detail.get("dishes").get(0).get("price").decimalValue()),
                    "详情要带内含菜品单价");

            mockMvc.perform(withToken(get("/api/user/setmeal/999999"), userToken))
                    .andExpect(jsonPath("$.code").value(404));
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

    private MockHttpServletRequestBuilder addCart(String body) {
        return withToken(post("/api/user/cart/add"), userToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private JsonNode getJson(String url, String token) throws Exception {
        MvcResult result = mockMvc.perform(withToken(get(url), token))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).at("/data");
    }

    private long createDish(String name, String price) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("categoryId", CATEGORY_DISH);
        body.put("price", new BigDecimal(price));
        body.put("description", "自动化测试用，用后即删");
        body.put("status", 1);
        body.put("sort", 997);
        MvcResult result = mockMvc.perform(withToken(post("/api/shop/dish"), shopToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).at("/data/id").asLong();
    }

    private long createSetmeal(String name, String price, long[] dishIds, int[] copies) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("categoryId", CATEGORY_SETMEAL);
        body.put("price", new BigDecimal(price));
        body.put("description", "自动化测试用，用后即删");
        body.put("status", 1);
        List<Map<String, Object>> items = new ArrayList<>();
        for (int i = 0; i < dishIds.length; i++) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("dishId", dishIds[i]);
            item.put("copies", copies[i]);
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

    private void deleteSetmealQuietly(long setmealId) {
        if (setmealId <= 0) {
            return;
        }
        try {
            mockMvc.perform(withToken(delete("/api/shop/setmeal/" + setmealId), shopToken));
        } catch (Exception ignored) {
            // 清理失败不影响断言结论
        }
    }

    private void deleteDishQuietly(long dishId) {
        try {
            mockMvc.perform(withToken(delete("/api/shop/dish/" + dishId), shopToken));
        } catch (Exception ignored) {
            // 同上
        }
    }
}
