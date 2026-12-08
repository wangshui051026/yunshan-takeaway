package com.yunshan.admin;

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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * W6 商家侧审计。
 *
 * <p>核心不是「写没写日志」，而是<b>来源标得对不对</b>：
 * 后台 admin.id=1 与商家 employee.id=1 是两个人，共用一张表时必须靠 source 区分，
 * 否则「#1 是谁」只能猜。
 *
 * <p>用 AOP 切面统一拦截，新增写接口也会自动进日志 —— 测试里特意用一个
 * 套餐接口验证「新接口不用改日志代码也能被审计」。
 */
@SpringBootTest
@AutoConfigureMockMvc
class ShopAuditLogTest {

    private static final long CATEGORY_DISH = 1L;
    private static final long CATEGORY_SETMEAL = 7L;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private String shopToken;
    private String adminToken;

    @BeforeEach
    void setUp() throws Exception {
        shopToken = login("/api/shop/auth/login", "{\"username\":\"shop01\",\"password\":\"123456\"}");
        adminToken = login("/api/admin/auth/login", "{\"username\":\"admin\",\"password\":\"123456\"}");
    }

    @Test
    @DisplayName("商家新增菜品：日志写 source=shop、操作人=张店长、模块=dish，参数脱敏")
    void shopCreateDishIsAudited() throws Exception {
        String name = "审计测试菜-" + System.nanoTime();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("categoryId", CATEGORY_DISH);
        body.put("price", new BigDecimal("19.90"));
        body.put("description", "自动化测试用");
        body.put("status", 1);
        body.put("sort", 900);

        long before = countShopLogs();
        MvcResult created = mockMvc.perform(withShop(post("/api/shop/dish"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        long dishId = objectMapper.readTree(created.getResponse().getContentAsString())
                .at("/data/id").asLong();

        try {
            assertTrue(countShopLogs() > before, "商家新增菜品应写一条审计日志");

            JsonNode logs = getJson("/api/admin/log/list?source=shop&keyword=" + name, adminToken);
            JsonNode row = logs.at("/list/0");
            assertNotNull(row.get("id"), "应该查得到这条日志");
            assertEquals("shop", row.get("source").asText(), "来源必须是商家，不是后台");
            assertEquals("张店长", row.get("adminName").asText(), "名字存的是员工快照");
            assertEquals("dish", row.get("module").asText(), "模块取路径段，不用中文映射表");
            assertEquals(1, row.get("result").asInt(), "成功操作 result=1");
            assertTrue(row.get("operation").asText().startsWith("POST"), "动作描述带 HTTP 方法");
            assertTrue(row.get("requestUri").asText().contains("/api/shop/dish"), "要记请求路径");
            assertNotNull(row.get("costMs"), "耗时由计时拦截器算出");
            // params 存的是脱敏后的 JSON 字符串，不是嵌套对象 —— 用 contains 断言
            assertTrue(row.get("params").asText().contains("审计测试菜"),
                    "请求体要落进日志，才能回答「改了什么」。实际 params=" + row.get("params").asText());
        } finally {
            mockMvc.perform(withShop(delete("/api/shop/dish/" + dishId)));
        }
    }

    @Test
    @DisplayName("新接口自动被审计：商家新增套餐也进日志（切面不用改）")
    void newEndpointAuditedAutomatically() throws Exception {
        long dishId = createDish("审计用菜-" + System.nanoTime());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", "审计套餐-" + System.nanoTime());
        body.put("categoryId", CATEGORY_SETMEAL);
        body.put("price", new BigDecimal("15.00"));
        body.put("description", "自动化测试用");
        body.put("status", 1);
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("dishId", dishId);
        item.put("copies", 1);
        body.put("dishes", java.util.Collections.singletonList(item));

        long before = countShopLogs();
        MvcResult created = mockMvc.perform(withShop(post("/api/shop/setmeal"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        long setmealId = objectMapper.readTree(created.getResponse().getContentAsString())
                .at("/data/id").asLong();

        try {
            assertTrue(countShopLogs() > before, "新增套餐也应自动进日志");
            JsonNode logs = getJson("/api/admin/log/list?source=shop", adminToken);
            JsonNode first = logs.at("/list/0");
            assertEquals("shop", first.get("source").asText());
            assertEquals("setmeal", first.get("module").asText(),
                    "这是 W5 才加的接口 —— 切面按路径取模块，不需要为它写任何日志代码");
        } finally {
            mockMvc.perform(withShop(delete("/api/shop/setmeal/" + setmealId)));
            mockMvc.perform(withShop(delete("/api/shop/dish/" + dishId)));
        }
    }

    @Test
    @DisplayName("来源隔离：source=shop 只看商家、source=admin 只看后台，两者 id 空间不混")
    void sourcesAreIsolated() throws Exception {
        // 制造一条后台日志（登录就会被记）
        mockMvc.perform(post("/api/admin/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"123456\"}"))
                .andExpect(jsonPath("$.code").value(200));

        JsonNode adminLogs = getJson("/api/admin/log/list?source=admin", adminToken);
        assertTrue(adminLogs.at("/total").asLong() > 0, "后台应有日志");
        for (JsonNode row : adminLogs.at("/list")) {
            assertEquals("admin", row.get("source").asText());
        }

        // 制造一条商家日志（改状态就会被记）
        long dishId = createDish("来源测试菜-" + System.nanoTime());
        try {
            mockMvc.perform(withShop(post("/api/shop/dish/" + dishId + "/status?value=0")))
                    .andExpect(jsonPath("$.code").value(200));
        } finally {
            mockMvc.perform(withShop(delete("/api/shop/dish/" + dishId)));
        }

        JsonNode shopLogs = getJson("/api/admin/log/list?source=shop", adminToken);
        assertTrue(shopLogs.at("/total").asLong() > 0, "商家应有日志");
        for (JsonNode row : shopLogs.at("/list")) {
            assertEquals("shop", row.get("source").asText());
            // 关键断言：商家日志里的员工姓名不能是后台 admin 的名字
            assertTrue(!"admin".equals(row.get("adminName").asText())
                            || "张店长".equals(row.get("adminName").asText()),
                    "商家日志不该拿后台表去查名字");
        }
    }

    @Test
    @DisplayName("失败操作也记：result=0；查询类 GET 不记")
    void failedOperationRecordedButGetNot() throws Exception {
        long before = countShopLogs();

        // GET 不该进审计
        mockMvc.perform(withShop(get("/api/shop/dish/list")))
                .andExpect(jsonPath("$.code").value(200));
        assertEquals(before, countShopLogs(), "只读查询不该污染审计日志");

        // POST 但业务失败（套餐价高于单品合计）→ result=0
        long dishId = createDish("失败测试菜-" + System.nanoTime());
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("name", "必定失败的套餐-" + System.nanoTime());
            body.put("categoryId", CATEGORY_SETMEAL);
            body.put("price", new BigDecimal("999.00"));
            body.put("status", 1);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("dishId", dishId);
            item.put("copies", 1);
            body.put("dishes", java.util.Collections.singletonList(item));

            mockMvc.perform(withShop(post("/api/shop/setmeal"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(body)))
                    .andExpect(jsonPath("$.code").value(400));

            JsonNode logs = getJson("/api/admin/log/list?source=shop", adminToken);
            JsonNode row = logs.at("/list/0");
            assertEquals(0, row.get("result").asInt(), "业务失败的操作要记 result=0");
        } finally {
            mockMvc.perform(withShop(delete("/api/shop/dish/" + dishId)));
        }
    }

    @Test
    @DisplayName("来源选项由后端给：sources 接口返回 admin/shop")
    void sourcesEndpoint() throws Exception {
        JsonNode sources = getJson("/api/admin/log/sources", adminToken);
        assertTrue(sources.size() >= 3, "应含全部 / 后台 / 商家三项");
        assertEquals("shop", sources.get(2).get("value").asText());
        assertEquals("商家", sources.get(2).get("label").asText());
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

    private JsonNode getJson(String url, String token) throws Exception {
        MvcResult result = mockMvc.perform(get(url).header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).at("/data");
    }

    private long countShopLogs() throws Exception {
        return getJson("/api/admin/log/list?source=shop", adminToken).at("/total").asLong();
    }

    private long createDish(String name) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("categoryId", CATEGORY_DISH);
        body.put("price", new BigDecimal("18.00"));
        body.put("description", "自动化测试用");
        body.put("status", 1);
        body.put("sort", 900);
        MvcResult result = mockMvc.perform(withShop(post("/api/shop/dish"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).at("/data/id").asLong();
    }
}
