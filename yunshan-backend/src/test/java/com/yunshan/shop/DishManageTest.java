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

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 菜品管理（W3）：CRUD、口味全量替换、上下架、删除保护、分类约束。
 *
 * <p>所有用例都不依赖种子菜品数量，只比较「自己创建前后」的相对变化——
 * 换个演示库也不会红一片。
 */
@SpringBootTest
@AutoConfigureMockMvc
class DishManageTest {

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
    @DisplayName("列表：带分类名、口味、销量、在途单数")
    void listShouldCarryManageFields() throws Exception {
        JsonNode list = getJson("/api/shop/dish/list", "$.data", shopToken);
        assertTrue(list.size() > 0, "种子库应有菜品");

        JsonNode first = list.get(0);
        assertNotNull(first.get("categoryName"), "列表要带分类名，否则前端还得再查一次分类");
        assertNotNull(first.get("soldCount"));
        assertNotNull(first.get("activeOrders"));
        assertNotNull(first.get("flavors"), "没有口味时给空数组，不给 null");
    }

    @Test
    @DisplayName("新增 → 详情 → 顾客端菜单可见；口味按入参顺序保存")
    void createThenVisibleToCustomer() throws Exception {
        long dishId = createDish("测试毛血旺", "39.90", new String[][]{{"辣度", "微辣,中辣,重辣"}, {"忌口", "不要葱"}});
        try {
            JsonNode detail = getJson("/api/shop/dish/" + dishId, "$.data", shopToken);
            assertEquals("测试毛血旺", detail.get("name").asText());
            assertEquals(2, detail.get("flavors").size());
            assertEquals("辣度", detail.get("flavors").get(0).get("name").asText());
            assertEquals(3, detail.get("flavors").get(0).get("values").size());
            assertTrue(detail.get("flavors").get(0).get("required").asBoolean(), "辣度必选");
            assertTrue(!detail.get("flavors").get(1).get("required").asBoolean(), "忌口选填");

            // 顾客端详情也应带出同样的分组
            JsonNode customer = getJson("/api/user/dish/" + dishId, "$.data", userToken);
            assertEquals(2, customer.get("flavors").size());
        } finally {
            deleteQuietly(dishId);
        }
    }

    @Test
    @DisplayName("编辑：口味全量替换，不传 flavors 则保持原样")
    void updateReplacesFlavors() throws Exception {
        long dishId = createDish("测试回锅肉", "26.00", new String[][]{{"辣度", "微辣,中辣"}});
        try {
            // 只改价格，不动口味
            Map<String, Object> priceOnly = baseDish("测试回锅肉", "28.50");
            mockMvc.perform(withToken(put("/api/shop/dish/" + dishId), shopToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(priceOnly)))
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.price").value(28.50))
                    .andExpect(jsonPath("$.data.flavors.length()").value(1));

            // 传 flavors=[] → 清空
            Map<String, Object> clear = baseDish("测试回锅肉", "28.50");
            clear.put("flavors", java.util.Collections.emptyList());
            mockMvc.perform(withToken(put("/api/shop/dish/" + dishId), shopToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(clear)))
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.flavors.length()").value(0));
        } finally {
            deleteQuietly(dishId);
        }
    }

    @Test
    @DisplayName("停售后：顾客端菜单看不到、下单被拒；再起售恢复")
    void offlineHidesFromMenu() throws Exception {
        long dishId = createDish("测试停售菜", "9.90", null);
        try {
            mockMvc.perform(withToken(post("/api/shop/dish/" + dishId + "/status?value=0"), shopToken))
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.status").value(0));

            JsonNode menu = getJson("/api/user/dish/menu", "$.data", userToken);
            assertTrue(!menuContains(menu, dishId), "停售的菜不该出现在顾客菜单里");

            // 直接下单也要被拦（购物车绕过菜单的路径）
            mockMvc.perform(withToken(post("/api/user/order/submit"), userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"items\":[{\"dishId\":" + dishId + ",\"number\":1}],"
                                    + "\"idempotencyKey\":\"offline-" + dishId + "\"}"))
                    .andExpect(jsonPath("$.code").value(600))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("已停售")));

            mockMvc.perform(withToken(post("/api/shop/dish/" + dishId + "/status?value=1"), shopToken))
                    .andExpect(jsonPath("$.data.status").value(1));
            assertTrue(menuContains(getJson("/api/user/dish/menu", "$.data", userToken), dishId),
                    "起售后应重新出现");
        } finally {
            deleteQuietly(dishId);
        }
    }

    @Test
    @DisplayName("删除：有在途订单拒绝；清掉订单后能删，购物车同步清理")
    void deleteGuardedByActiveOrders() throws Exception {
        long dishId = createDish("测试删除菜", "12.00", null);
        String orderId = null;
        try {
            mockMvc.perform(withToken(post("/api/user/cart/add"), userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"dishId\":" + dishId + ",\"number\":1}"))
                    .andExpect(jsonPath("$.code").value(200));

            MvcResult sub = mockMvc.perform(withToken(post("/api/user/order/submit"), userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"items\":[{\"dishId\":" + dishId + ",\"number\":1}],"
                                    + "\"idempotencyKey\":\"del-guard-" + dishId + "\"}"))
                    .andExpect(jsonPath("$.code").value(200))
                    .andReturn();
            orderId = objectMapper.readTree(sub.getResponse().getContentAsString())
                    .get("data").get("orderId").asText();

            mockMvc.perform(withToken(delete("/api/shop/dish/" + dishId), shopToken))
                    .andExpect(jsonPath("$.code").value(600))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("进行中的订单")));

            // 取消掉订单（1→6），在途单清零后应可删
            mockMvc.perform(withToken(post("/api/user/order/" + orderId + "/cancel"), userToken))
                    .andExpect(jsonPath("$.code").value(200));
            orderId = null;

            // 再放一件到购物车，验证删除会顺手清理
            mockMvc.perform(withToken(post("/api/user/cart/add"), userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"dishId\":" + dishId + ",\"number\":2}"))
                    .andExpect(jsonPath("$.code").value(200));

            mockMvc.perform(withToken(delete("/api/shop/dish/" + dishId), shopToken))
                    .andExpect(jsonPath("$.code").value(200));

            JsonNode cart = getJson("/api/user/cart/list", "$.data", userToken);
            for (JsonNode item : cart.get("items")) {
                assertTrue(item.get("dishId").asLong() != dishId, "删除菜品后购物车不该残留该菜");
            }
        } finally {
            if (orderId != null) {
                mockMvc.perform(withToken(post("/api/user/order/" + orderId + "/cancel"), userToken));
            }
            deleteQuietly(dishId);
        }
    }

    @Test
    @DisplayName("分类：重名拒绝、有菜不能删、删空后可删")
    void categoryRules() throws Exception {
        String name = "测试分类" + System.currentTimeMillis() % 100000;
        MvcResult created = mockMvc.perform(withToken(post("/api/shop/category"), shopToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\",\"sort\":99}"))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.dishCount").value(0))
                .andReturn();
        long categoryId = objectMapper.readTree(created.getResponse().getContentAsString())
                .get("data").get("id").asLong();

        try {
            mockMvc.perform(withToken(post("/api/shop/category"), shopToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"" + name + "\"}"))
                    .andExpect(jsonPath("$.code").value(400))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("已经有叫")));

            long dishId = createDishWithCategory("测试分类菜", "8.00", categoryId);
            mockMvc.perform(withToken(delete("/api/shop/category/" + categoryId), shopToken))
                    .andExpect(jsonPath("$.code").value(600))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("先移走")));

            deleteQuietly(dishId);
            mockMvc.perform(withToken(delete("/api/shop/category/" + categoryId), shopToken))
                    .andExpect(jsonPath("$.code").value(200));
        } finally {
            mockMvc.perform(withToken(delete("/api/shop/category/" + categoryId), shopToken));
        }
    }

    @Test
    @DisplayName("校验：价格 0 / 缺名称 被拒；越权：用户令牌打商家接口 401")
    void validationAndIsolation() throws Exception {
        mockMvc.perform(withToken(post("/api/shop/dish"), shopToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\",\"categoryId\":1,\"price\":0}"))
                .andExpect(jsonPath("$.code").value(400));

        mockMvc.perform(withToken(get("/api/shop/dish/list"), userToken))
                .andExpect(status().isUnauthorized());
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

    /** 统一用 Jackson 读树：JsonPath 会把对象读成 LinkedHashMap，再声明成 JsonNode 就是 ClassCast。 */
    private JsonNode getJson(String url, String path, String token) throws Exception {
        MvcResult result = mockMvc.perform(withToken(get(url), token))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).at("/data");
    }

    private long createDish(String name, String price, String[][] flavors) throws Exception {
        return createDishWithCategory(name, price, 1L, flavors);
    }

    private long createDishWithCategory(String name, String price, long categoryId) throws Exception {
        return createDishWithCategory(name, price, categoryId, null);
    }

    private long createDishWithCategory(String name, String price, long categoryId, String[][] flavors)
            throws Exception {
        Map<String, Object> body = baseDish(name, price);
        body.put("categoryId", categoryId);
        if (flavors != null) {
            java.util.List<Map<String, Object>> groups = new java.util.ArrayList<>();
            for (String[] group : flavors) {
                Map<String, Object> g = new LinkedHashMap<>();
                g.put("name", group[0]);
                g.put("values", java.util.Arrays.asList(group[1].split(",")));
                groups.add(g);
            }
            body.put("flavors", groups);
        }
        MvcResult result = mockMvc.perform(withToken(post("/api/shop/dish"), shopToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode created = objectMapper.readTree(result.getResponse().getContentAsString()).get("data");
        return created.get("id").asLong();
    }

    private Map<String, Object> baseDish(String name, String price) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("categoryId", 1);
        body.put("price", new java.math.BigDecimal(price));
        body.put("description", "自动化测试用，用后即删");
        body.put("status", 1);
        body.put("sort", 999);
        return body;
    }

    private boolean menuContains(JsonNode menu, long dishId) {
        for (JsonNode category : menu) {
            for (JsonNode dish : category.get("dishes")) {
                if (dish.get("id").asLong() == dishId) {
                    return true;
                }
            }
        }
        return false;
    }

    private void deleteQuietly(long dishId) {
        try {
            mockMvc.perform(withToken(delete("/api/shop/dish/" + dishId), shopToken));
        } catch (Exception ignored) {
            // 清理失败不影响断言结论
        }
    }
}
