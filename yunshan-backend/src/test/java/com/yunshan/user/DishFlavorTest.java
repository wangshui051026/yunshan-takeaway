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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 菜品口味（W2）：分组下发、加购校验、同菜不同口味分行、下单落库。
 *
 * <p>种子数据：dish 1 = 只有「辣度」；dish 3 = 「辣度 + 忌口」；dish 5 = 只有「忌口」（全选填）。
 */
@SpringBootTest
@AutoConfigureMockMvc
class DishFlavorTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private String token;

    @BeforeEach
    void setUp() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/user/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"13800138000\",\"code\":\"1234\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        token = JsonPath.read(result.getResponse().getContentAsString(), "$.data.token");
        mockMvc.perform(auth(delete("/api/user/cart/clear"))).andExpect(status().isOk());
    }

    @Test
    @DisplayName("详情接口下发口味分组，必选/选填标记正确")
    void detailShouldExposeFlavorGroups() throws Exception {
        JsonNode data = getJson("/api/user/dish/3", "$.data");
        JsonNode flavors = data.get("flavors");
        assertEquals(2, flavors.size(), "dish 3 应有辣度 + 忌口两组");

        JsonNode spicy = flavors.get(0);
        assertEquals("辣度", spicy.get("name").asText());
        assertTrue(spicy.get("required").asBoolean(), "辣度必选");
        assertEquals(3, spicy.get("values").size());

        JsonNode avoid = flavors.get(1);
        assertEquals("忌口", avoid.get("name").asText());
        assertFalse(avoid.get("required").asBoolean(), "忌口选填");

        // 菜单列表只带 hasFlavor 标记，不带分组（省流量）
        JsonNode menu = getJson("/api/user/dish/menu", "$.data");
        JsonNode dish1 = null;
        for (JsonNode category : menu) {
            for (JsonNode dish : category.get("dishes")) {
                if (dish.get("id").asLong() == 1L) {
                    dish1 = dish;
                }
            }
        }
        assertTrue(dish1 != null, "菜单里应有 dish 1");
        assertTrue(dish1.get("hasFlavor").asBoolean(), "宫保鸡丁需要选规格");
        assertTrue(dish1.get("flavors") == null || dish1.get("flavors").isNull(), "菜单不下发口味分组");
    }

    @Test
    @DisplayName("加购带口味：合并键按菜品+口味分开")
    void cartShouldMergeByDishAndFlavor() throws Exception {
        addCart(3, 1, "微辣、不要香菜").andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.flavor").value("微辣、不要香菜"));

        // 同菜同口味 → 合并数量
        addCart(3, 2, "微辣、不要香菜").andExpect(jsonPath("$.data.number").value(3));

        // 同菜不同口味 → 新起一行
        addCart(3, 1, "中辣、免蒜").andExpect(jsonPath("$.data.number").value(1));

        JsonNode cart = getJson("/api/user/cart/list", "$.data");
        assertEquals(2, cart.get("items").size(), "两种口味应分成两行");
        assertEquals(4, cart.get("totalNumber").asInt());
    }

    @Test
    @DisplayName("非法口味拒绝：不在可选范围 / 同组多选；未填则放行")
    void invalidFlavorShouldBeRejected() throws Exception {
        addCart(3, 1, "变态辣").andExpect(jsonPath("$.code").value(400));
        addCart(3, 1, "微辣、中辣").andExpect(jsonPath("$.code").value(400));
        // 不填口味放行：口味是偏好，不是交易规则；必选只由界面把关（required 标记已下发）
        addCart(1, 1, null).andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.flavor").doesNotExist());
        // dish 5 只有忌口（选填），同样放行
        addCart(5, 1, null).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("下单把口味写进 order_detail，非法口味在下单处被拦")
    void submitShouldPersistFlavor() throws Exception {
        MvcResult result = mockMvc.perform(auth(post("/api/user/order/submit"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[{\"dishId\":3,\"number\":1,\"flavor\":\"重辣、不要葱\"}],"
                                + "\"remark\":\"口味测试\",\"idempotencyKey\":\"flavor-test-1\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        long orderId = objectMapper.readTree(result.getResponse().getContentAsString())
                .get("data").get("orderId").asLong();

        mockMvc.perform(auth(get("/api/user/order/" + orderId)))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.details[0].flavor").value("重辣、不要葱"));

        // 绕过购物车直接下单，也必须被校验
        mockMvc.perform(auth(post("/api/user/order/submit"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[{\"dishId\":3,\"number\":1,\"flavor\":\"变态辣\"}],"
                                + "\"idempotencyKey\":\"flavor-test-2\"}"))
                .andExpect(jsonPath("$.code").value(400))
                // 错误信息要能指向具体哪道菜、哪个值不合规
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("变态辣")))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("水煮肉片")));
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder builder) {
        return builder.header("Authorization", "Bearer " + token);
    }

    private org.springframework.test.web.servlet.ResultActions addCart(long dishId, int number, String flavor)
            throws Exception {
        String body = "{\"dishId\":" + dishId + ",\"number\":" + number
                + (flavor == null ? "" : ",\"flavor\":\"" + flavor + "\"") + "}";
        return mockMvc.perform(auth(post("/api/user/cart/add"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private JsonNode getJson(String url, String path) throws Exception {
        MvcResult result = mockMvc.perform(auth(get(url)))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode root = objectMapper.readTree(result.getResponse().getContentAsString());
        return path.equals("$.data") ? root.get("data") : root.at(path);
    }
}
