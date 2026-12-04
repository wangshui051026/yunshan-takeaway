package com.yunshan.shop;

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
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * 排行榜的聚合口径（W7 回归）。
 *
 * <p>这一条是实测出来的真缺陷，不是理论担忧：`topDishes` 原来写成
 * {@code GROUP BY d.dish_id, d.name}，而 {@code order_detail.name} 是<b>下单那一刻的快照</b>
 * （菜品改名后历史订单保留旧名，这是刻意的）。于是同一道菜在榜上会拆成两行：
 *
 * <pre>
 *   红烧肉        2 份
 *   旧名红烧肉    3 份      ← 同一道 dish_id，却谁都不足以冲上第一
 * </pre>
 *
 * <p>正确口径是<b>只按 dish_id 分组</b>，显示名取当前菜名。
 * 后台热销 Top5 有同一个坑（原来按 name 分组），一并锁住。
 */
@SpringBootTest
@AutoConfigureMockMvc
class StatsRankAggregationTest {

    private static final long CATEGORY_DISH = 1L;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private String shopToken;
    private String userToken;
    private String adminToken;

    @BeforeEach
    void setUp() throws Exception {
        shopToken = login("/api/shop/auth/login", "{\"username\":\"shop01\",\"password\":\"123456\"}");
        userToken = login("/api/user/auth/login", "{\"phone\":\"13800138000\",\"code\":\"1234\"}");
        adminToken = login("/api/admin/auth/login", "{\"username\":\"admin\",\"password\":\"123456\"}");
    }

    @Test
    @DisplayName("菜品改名后：榜单按 dish_id 合并成一行，不拆成新旧两个名字")
    void renamedDishStaysOneRow() throws Exception {
        long dishId = createDish("改名榜测试菜");
        try {
            // 第一单：原名下单 2 份
            completeOrder(dishId, 2);

            // 改名（历史订单里的 name 快照不变，这正是要保住的行为）
            mockMvc.perform(withShop(put("/api/shop/dish/" + dishId))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(dishBody("改名后的菜"))))
                    .andExpect(jsonPath("$.code").value(200));

            // 第二单：新名下 3 份
            completeOrder(dishId, 3);

            JsonNode top = stats().get("topDishes");
            int rows = 0;
            long mergedQty = 0;
            String shownName = null;
            for (JsonNode row : top) {
                if (row.get("dishId").asLong() == dishId) {
                    rows++;
                    mergedQty += row.get("quantity").asLong();
                    shownName = row.get("name").asText();
                }
            }
            assertEquals(1, rows, "同一道菜改名后只能占一行，实际 " + rows + " 行");
            assertEquals(5, mergedQty, "2 份 + 3 份应合并为 5 份");
            assertEquals("改名后的菜", shownName, "榜上显示当前菜名，不是历史快照名");
        } finally {
            deleteDishQuietly(dishId);
        }
    }

    @Test
    @DisplayName("后台热销 Top5 同样按 dish_id 合并（原来按 name 分组，有同一个坑）")
    void adminTopDishesAlsoMerges() throws Exception {
        long dishId = createDish("后台榜测试菜");
        try {
            completeOrder(dishId, 1);
            mockMvc.perform(withShop(put("/api/shop/dish/" + dishId))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(dishBody("后台榜改名后"))))
                    .andExpect(jsonPath("$.code").value(200));
            completeOrder(dishId, 4);

            MvcResult result = mockMvc.perform(withAdmin(get("/api/admin/overview")))
                    .andExpect(jsonPath("$.code").value(200))
                    .andReturn();
            JsonNode top = objectMapper.readTree(result.getResponse().getContentAsString())
                    .at("/data/topDishes");

            int matching = 0;
            long qty = 0;
            for (JsonNode row : top) {
                if ("后台榜改名后".equals(row.get("name").asText())) {
                    matching++;
                    qty = row.get("quantity").asLong();
                }
            }
            // 要么合并成一行 5 份，要么因为 Top5 名额限制没进榜（那也不算分裂）
            if (matching > 0) {
                assertEquals(1, matching, "后台热销榜不该出现同名两行");
                assertEquals(5, qty, "1 份 + 4 份应合并为 5 份");
            }
        } finally {
            deleteDishQuietly(dishId);
        }
    }

    @Test
    @DisplayName("套餐改名后同样按 setmeal_id 合并")
    void renamedSetmealStaysOneRow() throws Exception {
        long dishId = createDish("套餐榜用菜");
        long setmealId = createSetmeal("套餐原名", dishId);
        try {
            buySetmeal(setmealId, 2);
            // 改套餐名与价格（价格要 ≤ 单品合计，这里单品 18 元 × 1 份）
            mockMvc.perform(withShop(put("/api/shop/setmeal/" + setmealId))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(setmealBody("套餐改名后", dishId))))
                    .andExpect(jsonPath("$.code").value(200));
            buySetmeal(setmealId, 1);

            JsonNode top = stats().get("topSetmeals");
            int rows = 0;
            long qty = 0;
            for (JsonNode row : top) {
                if (row.get("setmealId").asLong() == setmealId) {
                    rows++;
                    qty += row.get("quantity").asLong();
                }
            }
            assertEquals(1, rows, "同一套餐改名后只能占一行");
            assertEquals(3, qty, "2 份 + 1 份应合并为 3 份");
        } finally {
            deleteSetmealQuietly(setmealId);
            deleteDishQuietly(dishId);
        }
    }

    // ---------------- 工具 ----------------

    private String login(String url, String body) throws Exception {
        MvcResult result = mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.token");
    }

    private MockHttpServletRequestBuilder withShop(MockHttpServletRequestBuilder builder) {
        return builder.header("Authorization", "Bearer " + shopToken);
    }

    private MockHttpServletRequestBuilder withUser(MockHttpServletRequestBuilder builder) {
        return builder.header("Authorization", "Bearer " + userToken);
    }

    private MockHttpServletRequestBuilder withAdmin(MockHttpServletRequestBuilder builder) {
        return builder.header("Authorization", "Bearer " + adminToken);
    }

    private JsonNode stats() throws Exception {
        MvcResult result = mockMvc.perform(withShop(get("/api/shop/stats/overview?days=7")))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).at("/data");
    }

    private Map<String, Object> dishBody(String name) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("categoryId", CATEGORY_DISH);
        body.put("price", new BigDecimal("18.00"));
        body.put("description", "自动化测试用");
        body.put("status", 1);
        body.put("sort", 890);
        return body;
    }

    private long createDish(String name) throws Exception {
        MvcResult result = mockMvc.perform(withShop(post("/api/shop/dish"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dishBody(name))))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).at("/data/id").asLong();
    }

    private Map<String, Object> setmealBody(String name, long dishId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("categoryId", 7);
        body.put("price", new BigDecimal("16.00"));
        body.put("description", "自动化测试用");
        body.put("status", 1);
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("dishId", dishId);
        item.put("copies", 1);
        body.put("dishes", java.util.Collections.singletonList(item));
        return body;
    }

    private long createSetmeal(String name, long dishId) throws Exception {
        MvcResult result = mockMvc.perform(withShop(post("/api/shop/setmeal"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(setmealBody(name, dishId))))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).at("/data/id").asLong();
    }

    /** 下单 → 支付 → 接单 → 派送 → 完成，让销量真正进统计口径。 */
    private void completeOrder(long dishId, int number) throws Exception {
        MvcResult sub = mockMvc.perform(withUser(post("/api/user/order/submit"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[{\"dishId\":" + dishId + ",\"number\":" + number + "}],"
                                + "\"idempotencyKey\":\"rank-" + System.nanoTime() + "\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        long orderId = objectMapper.readTree(sub.getResponse().getContentAsString()).at("/data/orderId").asLong();
        mockMvc.perform(withUser(post("/api/user/order/" + orderId + "/pay"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"payMethod\":1}"))
                .andExpect(jsonPath("$.code").value(200));
        for (String action : new String[]{"accept", "deliver", "complete"}) {
            mockMvc.perform(withShop(post("/api/shop/order/" + orderId + "/" + action)))
                    .andExpect(jsonPath("$.code").value(200));
        }
    }

    private void buySetmeal(long setmealId, int number) throws Exception {
        MvcResult sub = mockMvc.perform(withUser(post("/api/user/order/submit"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[{\"setmealId\":" + setmealId + ",\"number\":" + number + "}],"
                                + "\"idempotencyKey\":\"rank-sm-" + System.nanoTime() + "\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        long orderId = objectMapper.readTree(sub.getResponse().getContentAsString()).at("/data/orderId").asLong();
        mockMvc.perform(withUser(post("/api/user/order/" + orderId + "/pay"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"payMethod\":1}"))
                .andExpect(jsonPath("$.code").value(200));
        for (String action : new String[]{"accept", "deliver", "complete"}) {
            mockMvc.perform(withShop(post("/api/shop/order/" + orderId + "/" + action)))
                    .andExpect(jsonPath("$.code").value(200));
        }
    }

    private void deleteDishQuietly(long dishId) {
        try {
            mockMvc.perform(withShop(delete("/api/shop/dish/" + dishId)));
        } catch (Exception ignored) {
            // 清理失败不影响断言
        }
    }

    private void deleteSetmealQuietly(long setmealId) {
        try {
            mockMvc.perform(withShop(delete("/api/shop/setmeal/" + setmealId)));
        } catch (Exception ignored) {
            // 同上
        }
    }
}
