package com.yunshan.marketing;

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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 券模板规则测试（营销模块 W12）：三类券的校验、发行量 CAS、删除保护、停用拦截。
 *
 * <p><b>为什么这些用例必须存在</b>：券是钱。一张「满 50 减 60」的券如果能存进去，
 * 顾客下单就会实付 0；一张没设封顶的折扣券在 2000 元团餐单上会让 300 元。
 * 这些都不是「理论上可能」，是配置页一次手误就能做出来的事。
 * 所以每条规则都要有一条测试盯着，而不是只写在 Service 的注释里。
 *
 * <p><b>用例不依赖种子数据</b>：所有券模板都由用例自己创建，断言的是「创建前后」的相对变化。
 * 换个演示库也不会红一片——这是 {@code DishManageTest} 定下的做法，这里照做。
 */
@SpringBootTest
@AutoConfigureMockMvc
@com.yunshan.testsupport.CleanExtensionTables
class CouponTemplateTest {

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
    }

    // ------------------------------------------------------------------
    // 1. 满减券：抵扣必须小于门槛
    // ------------------------------------------------------------------

    @Test
    @DisplayName("满减券抵扣 ≥ 门槛时拒绝创建：满 50 减 60 等于白送，不是力度大是标错价")
    void fullReductionMustBeLessThanThreshold() throws Exception {
        Map<String, Object> body = templateBody();
        body.put("type", 1);
        body.put("threshold", "50.00");
        body.put("discount", "60.00");

        String json = postJson("/api/shop/coupon/template", body, shopToken);
        assertEquals(400, code(json), "抵扣超过门槛必须被拒");
        String msg = msgOf(json);
        assertTrue(msg.contains("小于使用门槛"), "提示要说清是抵扣与门槛的关系，实际：" + msg);
        assertTrue(msg.contains("白送") || msg.contains("实付 0"), "还要说清后果，让人知道为什么不能这么配");

        // 边界：抵扣 = 门槛 同样不许（实付 0）
        body.put("discount", "50.00");
        String equal = postJson("/api/shop/coupon/template", body, shopToken);
        assertEquals(400, code(equal), "抵扣等于门槛也会实付 0，同样拒绝");
    }

    // ------------------------------------------------------------------
    // 2. 折扣券：必须设封顶
    // ------------------------------------------------------------------

    @Test
    @DisplayName("折扣券不填封顶直接拒绝：2000 元单打 85 折一次让 300 元，促销预算会被一笔吃光")
    void rateCouponMustHaveMaxDiscount() throws Exception {
        Map<String, Object> body = templateBody();
        body.put("type", 2);
        body.put("threshold", "0.00");
        body.put("discountRate", "0.85");
        // 故意不传 maxDiscount
        body.remove("maxDiscount");

        String json = postJson("/api/shop/coupon/template", body, shopToken);
        assertEquals(400, code(json), "折扣券缺封顶必须被拒");
        String msg = msgOf(json);
        assertTrue(msg.contains("封顶"), "提示里要点明缺的是封顶，实际：" + msg);

        // 补上封顶就能创建成功，且券面文案带上封顶信息
        body.put("maxDiscount", "30.00");
        MvcResult created = mockMvc.perform(with(post("/api/shop/coupon/template"), shopToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode data = objectMapper.readTree(created.getResponse().getContentAsString()).get("data");
        long templateId = data.get("id").asLong();
        try {
            assertTrue(data.get("faceText").asText().contains("最多减 30"),
                    "券面要写清封顶，否则顾客以为整单都打折，实际：" + data.get("faceText").asText());
        } finally {
            deleteQuietly(templateId);
        }
    }

    // ------------------------------------------------------------------
    // 3. 发行量 CAS 扣减
    // ------------------------------------------------------------------

    @Test
    @DisplayName("限量 2 张的券连领 3 次：第 3 次被拒，issued_count 精确停在 2，不超发")
    void issueCountShouldBeCappedByCas() throws Exception {
        Map<String, Object> body = templateBody();
        body.put("type", 1);
        body.put("threshold", "20.00");
        body.put("discount", "5.00");
        body.put("totalCount", 2);
        // 每人限领必须 <= 发行总量：产品有这条校验（一个人领光别人就没了）。
        // 想测「发行量先成为瓶颈」，就设成 2 —— 每人能领 2 张，
        // 但总共只有 2 张，所以第 3 次必然被「发完」拦下。
        body.put("perUserLimit", 2);
        long templateId = createTemplate(body);

        try {
            assertEquals(200, claim(templateId), "第 1 张应当领到");
            assertEquals(200, claim(templateId), "第 2 张应当领到");

            String third = claimRaw(templateId);
            assertEquals(600, code(third), "第 3 次必须被拒（发行量已满）");
            String msg = msgOf(third);
            assertTrue(msg.contains("领完") || msg.contains("发完"),
                    "提示要说清是领完了，实际：" + msg);

            // 副作用断言：issued_count 不能超过 total_count
            JsonNode detail = getJson("/api/shop/coupon/template/" + templateId);
            assertEquals(2, detail.get("issuedCount").asInt(), "已发放数必须精确等于发行量，不能超发");
            assertEquals(0, detail.get("remainCount").asInt(), "剩余应为 0");
            assertEquals(false, detail.get("claimable").asBoolean(), "领完了就不能再领");
        } finally {
            deleteQuietly(templateId);
        }
    }

    // ------------------------------------------------------------------
    // 4. 已发券的模板不能删
    // ------------------------------------------------------------------

    @Test
    @DisplayName("顾客手里还有能用的券时拒绝删除模板：删了这张券就查不到来源了")
    void cannotDeleteTemplateWithLiveCoupons() throws Exception {
        Map<String, Object> body = templateBody();
        body.put("type", 3);
        body.put("threshold", "0.00");
        body.put("discount", "8.00");
        body.put("validDays", 30);
        long templateId = createTemplate(body);

        assertEquals(200, claim(templateId), "先让顾客领一张，制造「手里有券」的状态");

        MvcResult removed = mockMvc.perform(with(delete("/api/shop/coupon/template/" + templateId), shopToken))
                .andReturn();
        String json = removed.getResponse().getContentAsString();
        assertEquals(600, code(json), "有未使用且未过期的券时必须拒绝删除");
        String msg = msgOf(json);
        assertTrue(msg.contains("停用"), "提示要给退路：想停发就停用，实际：" + msg);

        // 模板还在（删除被拒后不能真的删掉）
        JsonNode still = getJson("/api/shop/coupon/template/" + templateId);
        assertNotEquals(0, still.get("id").asLong(), "删除被拒后模板必须仍然存在");
    }

    // ------------------------------------------------------------------
    // 5. 停用的模板不能领
    // ------------------------------------------------------------------

    @Test
    @DisplayName("停用后顾客领不到：停用只拦新的领取，已发出去的券照常能用")
    void disabledTemplateCannotBeClaimed() throws Exception {
        Map<String, Object> body = templateBody();
        body.put("type", 1);
        body.put("threshold", "30.00");
        body.put("discount", "6.00");
        long templateId = createTemplate(body);

        try {
            mockMvc.perform(with(post("/api/shop/coupon/template/" + templateId + "/status")
                            .param("value", "0"), shopToken))
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.status").value(0))
                    .andExpect(jsonPath("$.data.statusText").value("已停用"));

            String json = claimRaw(templateId);
            assertEquals(600, code(json), "停用的券不能领");
            String msg = msgOf(json);
            assertTrue(msg.contains("停发") || msg.contains("停用"),
                    "提示要说清是被停发了，实际：" + msg);

            // 停用后仍出现在商家列表里（要能看见），但不出现在顾客领券中心
            JsonNode center = getJson("/api/user/coupon/center?pageSize=100");
            for (JsonNode item : center) {
                assertNotEquals(templateId, item.get("id").asLong(), "停用的券不该出现在领券中心");
            }
        } finally {
            deleteQuietly(templateId);
        }
    }

    // ------------------------------------------------------------------
    // 附加：后台只读（与菜品/套餐同一条边界 N-D04）
    // ------------------------------------------------------------------

    @Test
    @DisplayName("后台券监管是只读的：能看模板与统计，但不能新增/修改券")
    void adminCouponIsReadOnly() throws Exception {
        String adminToken = login("/api/admin/auth/login",
                "{\"username\":\"admin\",\"password\":\"123456\"}");

        mockMvc.perform(with(get("/api/admin/coupon/template/list"), adminToken))
                .andExpect(jsonPath("$.code").value(200));
        mockMvc.perform(with(get("/api/admin/coupon/stats"), adminToken))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.usedCount").exists())
                .andExpect(jsonPath("$.data.useRate").exists());

        // 写接口一律不存在：405 或 404 都算通过
        Map<String, Object> body = templateBody();
        int createStatus = mockMvc.perform(with(post("/api/admin/coupon/template"), adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andReturn().getResponse().getStatus();
        assertTrue(createStatus == 405 || createStatus == 404,
                "后台不该有新增券的接口，实际状态码：" + createStatus);

        // 后台不该有修改券的接口。
        //
        // 注意断言方式：本项目的 GlobalExceptionHandler 把一切都包成
        // HTTP 200 + 响应体里的 code（这是为了前端统一处理），
        // 所以「HTTP 状态码是 405」这个判断在这里不成立 ——
        // 路径 /api/admin/coupon/template/{id} 有 GET 映射，
        // Spring 会把 PUT 也算作「路由存在但方法不支持」，
        // 走进异常处理器后返回 HTTP 200 + body{code:500}。
        //
        // 真正要断言的是「这个操作没有成功」，即：
        //   - 要么 HTTP 405/404（没有这个入口）
        //   - 要么 body.code != 200（有入口但被拒）
        MvcResult putResult = mockMvc.perform(with(put("/api/admin/coupon/template/1"), adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andReturn();
        int httpStatus = putResult.getResponse().getStatus();
        String respBody = putResult.getResponse().getContentAsString();
        int bizCode = respBody == null || respBody.isEmpty() ? -1 : code(respBody);
        boolean rejected = httpStatus == 405 || httpStatus == 404 || bizCode != 200;
        assertTrue(rejected,
                "后台不该能改券：HTTP=" + httpStatus + " body.code=" + bizCode);
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    /** 一份合法的满减券基线，用例只改自己关心的字段。 */
    private Map<String, Object> templateBody() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", "测试券-" + System.nanoTime());
        body.put("type", 1);
        body.put("threshold", "50.00");
        body.put("discount", "10.00");
        body.put("totalCount", 0);
        body.put("perUserLimit", 1);
        body.put("validDays", 7);
        body.put("scope", 1);
        return body;
    }

    private long createTemplate(Map<String, Object> body) throws Exception {
        MvcResult result = mockMvc.perform(with(post("/api/shop/coupon/template"), shopToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return ((Number) JsonPath.read(result.getResponse().getContentAsString(), "$.data.id")).longValue();
    }

    private int claim(long templateId) throws Exception {
        return (Integer) JsonPath.read(claimRaw(templateId), "$.code");
    }

    private String claimRaw(long templateId) throws Exception {
        return mockMvc.perform(with(post("/api/user/coupon/claim/" + templateId), userToken))
                .andReturn().getResponse().getContentAsString();
    }

    /**
     * GET 并返回 data 节点。
     *
     * <p>token 按路径前缀自动选：三端令牌互相不通用（/api/user/** 只认顾客令牌），
     * 固定用 shopToken 会在访问顾客接口时拿到 401 —— 那不是产品的问题，
     * 是这个 helper 选错了身份。
     */
    private JsonNode getJson(String url) throws Exception {
        String token = url.startsWith("/api/user/") ? userToken : shopToken;
        MvcResult result = mockMvc.perform(with(get(url), token))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("data");
    }

    private String postJson(String url, Map<String, Object> body, String token) throws Exception {
        return mockMvc.perform(with(post(url), token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andReturn().getResponse().getContentAsString();
    }

    private void deleteQuietly(long templateId) {
        try {
            mockMvc.perform(with(delete("/api/shop/coupon/template/" + templateId), shopToken));
        } catch (Exception ignored) {
            // 清理失败不影响用例结论：券不能删是正确行为，残留数据由 reset-demo-data 复位
        }
    }


    /** JSON → code，显式 int 转换：JsonPath.read 的泛型返回会让 assertEquals 产生二义性。 */
    private int code(String json) {
        Integer value = JsonPath.read(json, "$.code");
        return value == null ? -1 : value.intValue();
    }

    /** JSON → msg，缺失时给空串而不是 null（断言里 contains 不会 NPE）。 */
    private String msgOf(String json) {
        String value = JsonPath.read(json, "$.msg");
        return value == null ? "" : value;
    }

    private MockHttpServletRequestBuilder with(MockHttpServletRequestBuilder builder, String token) {
        return builder.header("Authorization", "Bearer " + token);
    }

    private String login(String url, String body) throws Exception {
        MvcResult result = mockMvc.perform(post(url)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.token");
    }
}
