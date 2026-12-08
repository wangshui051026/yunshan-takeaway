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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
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
 * 套餐管理（W5）：CRUD、金额三件套、价格校验、上下架、删除保护、分类类型约束。
 *
 * <p>所有用例都<b>自己建套餐再自己删</b>，不依赖种子里的 2 个套餐 ——
 * 换一个演示库也不会红一片。唯一的例外是「菜单能看见套餐」那一条，
 * 它故意读种子数据，因为要验证的是「分类拼接」这条链路，不是自己造的套餐。
 */
@SpringBootTest
@AutoConfigureMockMvc
class SetmealManageTest {

    /** 套餐分类（type=2，种子里叫「超值套餐」）。 */
    private static final long CATEGORY_SETMEAL = 7L;
    /** 菜品分类（type=1，种子里叫「本店热销」）。 */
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
    @DisplayName("列表：带分类名、内含件数、单品合计、优惠额、销量、在途单数")
    void listShouldCarryDerivedAmounts() throws Exception {
        JsonNode list = getJson("/api/shop/setmeal/list", shopToken);
        assertTrue(list.size() > 0, "种子库应有套餐");

        JsonNode first = list.get(0);
        assertNotNull(first.get("categoryName"), "列表要带分类名，否则前端还得再查一次分类");
        assertNotNull(first.get("dishKinds"));
        assertNotNull(first.get("totalCopies"));
        assertNotNull(first.get("originalPrice"), "单品合计由服务端算");
        assertNotNull(first.get("discount"), "优惠额由服务端算");
        assertNotNull(first.get("soldCount"));
        assertNotNull(first.get("activeOrders"));
        assertNotNull(first.get("dishes"), "内含菜品要下发，商家要能看套餐里有什么");
    }

    @Test
    @DisplayName("新增：金额三件套算对（单品合计 30 + 4×2 = 38，价 32 → 省 6）")
    void createComputesAmounts() throws Exception {
        long dishA = createDish("套餐测试菜A", "30.00");
        long dishB = createDish("套餐测试菜B", "4.00");
        long setmealId = 0;
        try {
            // 菜 A 一份 30 + 菜 B 两份 8 = 38
            setmealId = createSetmeal("测试单人餐", "32.00", CATEGORY_SETMEAL,
                    new long[]{dishA, dishB}, new int[]{1, 2});

            JsonNode detail = getJson("/api/shop/setmeal/" + setmealId, shopToken);
            assertEquals("测试单人餐", detail.get("name").asText());
            assertEquals(0, new BigDecimal("32.00").compareTo(detail.get("price").decimalValue()));
            assertEquals(2, detail.get("dishKinds").asInt(), "两道菜");
            assertEquals(3, detail.get("totalCopies").asInt(), "共 3 份");
            assertEquals(0, new BigDecimal("38.00").compareTo(detail.get("originalPrice").decimalValue()),
                    "单品合计 = 30 + 4×2");
            assertEquals(0, new BigDecimal("6.00").compareTo(detail.get("discount").decimalValue()),
                    "省 6 元");
            assertEquals(2, detail.get("dishes").size());
            assertEquals("套餐测试菜B", detail.get("dishes").get(1).get("name").asText());
            assertEquals(2, detail.get("dishes").get(1).get("copies").asInt());
        } finally {
            deleteQuietly(setmealId);
            deleteDishQuietly(dishA);
            deleteDishQuietly(dishB);
        }
    }

    @Test
    @DisplayName("价格校验：高于单品合计拒绝；等于合计放行；0 元被 @DecimalMin 拦")
    void priceGuards() throws Exception {
        long dishA = createDish("价格校验菜", "20.00");
        try {
            // 套餐价 25 > 单品合计 20：这是标错价，不是自由定价
            mockMvc.perform(withToken(post("/api/shop/setmeal"), shopToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    body("贵套餐", "25.00", CATEGORY_SETMEAL, new long[]{dishA}, new int[]{1}))))
                    .andExpect(jsonPath("$.code").value(400))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("高于内含菜品合计")));

            // 等于合计：不省钱但不该拒绝（有些店确实按原价组合卖）
            long equalId = createSetmeal("平价套餐", "20.00", CATEGORY_SETMEAL, new long[]{dishA}, new int[]{1});
            JsonNode detail = getJson("/api/shop/setmeal/" + equalId, shopToken);
            assertEquals(0, BigDecimal.ZERO.compareTo(detail.get("discount").decimalValue()), "不省也不亏");
            deleteQuietly(equalId);

            // 0 元：Bean Validation 直接拦
            mockMvc.perform(withToken(post("/api/shop/setmeal"), shopToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    body("白送套餐", "0.00", CATEGORY_SETMEAL, new long[]{dishA}, new int[]{1}))))
                    .andExpect(jsonPath("$.code").value(400));
        } finally {
            deleteDishQuietly(dishA);
        }
    }

    @Test
    @DisplayName("分类类型：套餐挂到菜品分类被拒；分类不存在也被拒")
    void categoryTypeGuarded() throws Exception {
        long dishA = createDish("分类校验菜", "15.00");
        try {
            mockMvc.perform(withToken(post("/api/shop/setmeal"), shopToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    body("错分类套餐", "12.00", CATEGORY_DISH, new long[]{dishA}, new int[]{1}))))
                    .andExpect(jsonPath("$.code").value(400))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("是菜品分类")));

            mockMvc.perform(withToken(post("/api/shop/setmeal"), shopToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    body("无分类套餐", "12.00", 999999L, new long[]{dishA}, new int[]{1}))))
                    .andExpect(jsonPath("$.code").value(400))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("分类不存在")));
        } finally {
            deleteDishQuietly(dishA);
        }
    }

    @Test
    @DisplayName("内含菜品：不许重复、不许空、菜品不存在要拦")
    void itemGuards() throws Exception {
        long dishA = createDish("内含校验菜", "10.00");
        try {
            // 同一道菜勾两次：是要两份请改份数，不是加两行
            mockMvc.perform(withToken(post("/api/shop/setmeal"), shopToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    body("重复菜套餐", "15.00", CATEGORY_SETMEAL,
                                            new long[]{dishA, dishA}, new int[]{1, 1}))))
                    .andExpect(jsonPath("$.code").value(400))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("不能重复加进套餐")));

            // 空数组：@NotEmpty
            mockMvc.perform(withToken(post("/api/shop/setmeal"), shopToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    body("空套餐", "15.00", CATEGORY_SETMEAL, new long[0], new int[0]))))
                    .andExpect(jsonPath("$.code").value(400));

            // 菜品不存在
            mockMvc.perform(withToken(post("/api/shop/setmeal"), shopToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    body("幽灵菜套餐", "15.00", CATEGORY_SETMEAL,
                                            new long[]{999999L}, new int[]{1}))))
                    .andExpect(jsonPath("$.code").value(400))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("菜品不存在")));
        } finally {
            deleteDishQuietly(dishA);
        }
    }

    @Test
    @DisplayName("编辑：内含菜品全量替换，金额随之重算")
    void updateReplacesItems() throws Exception {
        long dishA = createDish("替换菜A", "10.00");
        long dishB = createDish("替换菜B", "6.00");
        long setmealId = 0;
        try {
            setmealId = createSetmeal("替换测试餐", "8.00", CATEGORY_SETMEAL, new long[]{dishA}, new int[]{1});
            JsonNode before = getJson("/api/shop/setmeal/" + setmealId, shopToken);
            assertEquals(1, before.get("dishKinds").asInt());

            // 换成 A×1 + B×2 = 10 + 12 = 22，价改成 18
            mockMvc.perform(withToken(put("/api/shop/setmeal/" + setmealId), shopToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    body("替换测试餐", "18.00", CATEGORY_SETMEAL,
                                            new long[]{dishA, dishB}, new int[]{1, 2}))))
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.dishKinds").value(2))
                    .andExpect(jsonPath("$.data.totalCopies").value(3));

            JsonNode after = getJson("/api/shop/setmeal/" + setmealId, shopToken);
            assertEquals(0, new BigDecimal("22.00").compareTo(after.get("originalPrice").decimalValue()));
            assertEquals(0, new BigDecimal("4.00").compareTo(after.get("discount").decimalValue()));
        } finally {
            deleteQuietly(setmealId);
            deleteDishQuietly(dishA);
            deleteDishQuietly(dishB);
        }
    }

    @Test
    @DisplayName("停售：顾客端菜单与详情都看不到；起售恢复")
    void offlineHidesFromCustomer() throws Exception {
        long dishA = createDish("停售测试菜", "12.00");
        long setmealId = 0;
        try {
            setmealId = createSetmeal("停售测试餐", "10.00", CATEGORY_SETMEAL, new long[]{dishA}, new int[]{1});
            assertTrue(menuContainsSetmeal(setmealId), "起售时应出现在菜单");

            mockMvc.perform(withToken(post("/api/shop/setmeal/" + setmealId + "/status?value=0"), shopToken))
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.status").value(0));

            assertTrue(!menuContainsSetmeal(setmealId), "停售的套餐不该出现在顾客菜单里");

            // 详情也不给：停售与不存在对顾客是同一件事
            mockMvc.perform(withToken(get("/api/user/setmeal/" + setmealId), userToken))
                    .andExpect(jsonPath("$.code").value(404));

            mockMvc.perform(withToken(post("/api/shop/setmeal/" + setmealId + "/status?value=1"), shopToken))
                    .andExpect(jsonPath("$.data.status").value(1));
            assertTrue(menuContainsSetmeal(setmealId), "起售后应重新出现");
        } finally {
            deleteQuietly(setmealId);
            deleteDishQuietly(dishA);
        }
    }

    @Test
    @DisplayName("删除：有在途订单拒绝；清掉订单后能删，购物车同步清理")
    void deleteGuardedByActiveOrders() throws Exception {
        long dishA = createDish("删除测试菜", "12.00");
        long setmealId = 0;
        try {
            setmealId = createSetmeal("删除测试餐", "10.00", CATEGORY_SETMEAL, new long[]{dishA}, new int[]{1});

            // 加进购物车：删套餐时要连带清掉这一行
            mockMvc.perform(withToken(post("/api/user/cart/add"), userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"setmealId\":" + setmealId + ",\"number\":1}"))
                    .andExpect(jsonPath("$.code").value(200));

            // 下一单不支付：进 1 待付款 = 在途
            MvcResult submitted = mockMvc.perform(withToken(post("/api/user/order/submit"), userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"items\":[{\"setmealId\":" + setmealId + ",\"number\":1}],"
                                    + "\"idempotencyKey\":\"setmeal-del-" + setmealId + "\"}"))
                    .andExpect(jsonPath("$.code").value(200))
                    .andReturn();
            long orderId = objectMapper.readTree(submitted.getResponse().getContentAsString())
                    .at("/data/orderId").asLong();

            // 有在途订单 → 拒绝删除，并指路停售
            mockMvc.perform(withToken(delete("/api/shop/setmeal/" + setmealId), shopToken))
                    .andExpect(jsonPath("$.code").value(600))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("进行中的订单")))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("停售")));

            // 取消订单 → 不再在途 → 能删
            mockMvc.perform(withToken(post("/api/user/order/" + orderId + "/cancel"), userToken))
                    .andExpect(jsonPath("$.code").value(200));

            mockMvc.perform(withToken(delete("/api/shop/setmeal/" + setmealId), shopToken))
                    .andExpect(jsonPath("$.code").value(200));
            setmealId = 0;

            // 购物车里那一行应该被清掉
            JsonNode cart = getJson("/api/user/cart/list", userToken);
            assertEquals(0, cart.get("items").size(), "删套餐要连带清购物车里的该套餐行");
        } finally {
            deleteQuietly(setmealId);
            deleteDishQuietly(dishA);
        }
    }

    @Test
    @DisplayName("校验与隔离：空名字/漏价格 400；用户令牌打商家接口 401")
    void validationAndIsolation() throws Exception {
        mockMvc.perform(withToken(post("/api/shop/setmeal"), shopToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\",\"categoryId\":7,\"price\":0,\"dishes\":[]}"))
                .andExpect(jsonPath("$.code").value(400));

        mockMvc.perform(withToken(get("/api/shop/setmeal/list"), userToken))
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

    private JsonNode getJson(String url, String token) throws Exception {
        MvcResult result = mockMvc.perform(withToken(get(url), token))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).at("/data");
    }

    /** 造一道测试菜（用菜品分类），返回 id。 */
    private long createDish(String name, String price) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("categoryId", CATEGORY_DISH);
        body.put("price", new BigDecimal(price));
        body.put("description", "自动化测试用，用后即删");
        body.put("status", 1);
        body.put("sort", 998);
        MvcResult result = mockMvc.perform(withToken(post("/api/shop/dish"), shopToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .at("/data/id").asLong();
    }

    private Map<String, Object> body(String name, String price, long categoryId,
                                     long[] dishIds, int[] copies) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("categoryId", categoryId);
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
        return body;
    }

    private long createSetmeal(String name, String price, long categoryId,
                               long[] dishIds, int[] copies) throws Exception {
        MvcResult result = mockMvc.perform(withToken(post("/api/shop/setmeal"), shopToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body(name, price, categoryId, dishIds, copies))))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .at("/data/id").asLong();
    }

    /** 菜单里有没有这个套餐（套餐在 setmeals 数组里，不在 dishes 里）。 */
    private boolean menuContainsSetmeal(long setmealId) throws Exception {
        JsonNode menu = getJson("/api/user/dish/menu", userToken);
        for (JsonNode category : menu) {
            JsonNode setmeals = category.get("setmeals");
            if (setmeals == null || setmeals.isNull()) {
                continue;
            }
            for (JsonNode setmeal : setmeals) {
                if (setmeal.get("id").asLong() == setmealId) {
                    return true;
                }
            }
        }
        return false;
    }

    private void deleteQuietly(long setmealId) {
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
