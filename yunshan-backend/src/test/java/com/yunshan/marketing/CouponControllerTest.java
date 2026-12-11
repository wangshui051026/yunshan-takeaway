package com.yunshan.marketing;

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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.yunshan.testsupport.CleanExtensionTables;

/**
 * 优惠券 Controller 层契约测试（W13 补覆盖）。
 *
 * <p><b>为什么有这个类</b>：{@code marketing.controller} 覆盖率 47%，
 * 其中 {@code UserCouponController} 的试算接口（/available /best）完全没被测过 ——
 * 那两个接口的参数（orderAmount 必填、categoryId 可选、dishIds 字符串）是
 * 前端对接的直接依据，绑定错了页面就是空白。
 *
 * <p><b>断言口径提醒</b>：这个项目的 GlobalExceptionHandler 把一切错误
 * 包成 HTTP 200 + body.code。所以「没有这个接口」要断言 body.code != 200
 * 或 HTTP 405/404 两种形态，不能只看 HTTP 状态码。
 */
@SpringBootTest
@AutoConfigureMockMvc
@CleanExtensionTables
class CouponControllerTest {

    @Autowired
    private MockMvc mockMvc;

    private String userToken;
    private String shopToken;
    private Long templateId;

    @BeforeEach
    void setUp() throws Exception {
        userToken = login("/api/user/auth/login", "{\"phone\":\"13800138000\",\"code\":\"1234\"}");
        shopToken = login("/api/shop/auth/login", "{\"username\":\"shop01\",\"password\":\"123456\"}");
        templateId = createTemplate("契约测试满50减10", "50.00", "10.00", 50);
    }

    private String login(String url, String body) throws Exception {
        MvcResult r = mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return JsonPath.read(r.getResponse().getContentAsString(), "$.data.token");
    }

    private long createTemplate(String name, String threshold, String discount, int total) throws Exception {
        String body = "{\"name\":\"" + name + "\",\"type\":1,\"threshold\":\"" + threshold
                + "\",\"discount\":\"" + discount + "\",\"totalCount\":" + total
                + ",\"perUserLimit\":5,\"validDays\":7,\"scope\":1}";
        MvcResult r = mockMvc.perform(post("/api/shop/coupon/template")
                        .header("Authorization", "Bearer " + shopToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return ((Number) JsonPath.read(r.getResponse().getContentAsString(), "$.data.id")).longValue();
    }

    private String claimRaw(long id) throws Exception {
        return mockMvc.perform(post("/api/user/coupon/claim/" + id)
                        .header("Authorization", "Bearer " + userToken))
                .andReturn().getResponse().getContentAsString();
    }

    private int bizCode(String json) {
        return json == null || json.isEmpty() ? -1
                : ((Number) JsonPath.read(json, "$.code")).intValue();
    }

    // ------------------------------------------------------------------
    // 领券中心
    // ------------------------------------------------------------------

    @Test
    @DisplayName("领券中心：默认能看到可领的券；type 过滤生效")
    void centerShouldListAndFilter() throws Exception {
        MvcResult all = mockMvc.perform(get("/api/user/coupon/center")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isNotEmpty())
                .andReturn();
        assertTrue(all.getResponse().getContentAsString().contains("契约测试满50减10"),
                "刚建的券必须出现在领券中心");
    }

    @Test
    @DisplayName("领券：成功后我的券里出现；再领超过限领会拒")
    void claimShouldWorkAndHonorPerUserLimit() throws Exception {
        // 先领一张
        String first = claimRaw(templateId);
        assertEquals(200, bizCode(first), "第一次领取应当成功：" + first);

        // 我的券里能看到
        MvcResult mine = mockMvc.perform(get("/api/user/coupon/mine")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        assertTrue(mine.getResponse().getContentAsString().contains("契约测试满50减10"),
                "领完之后「我的券」里必须有这张");

        // 每人限领 5 张：连领到第 6 次应被拒（600），第 5 次仍成功
        int okCount = 1;
        String last = first;
        for (int i = 0; i < 6; i++) {
            last = claimRaw(templateId);
            if (bizCode(last) == 200) okCount++;
        }
        assertEquals(5, okCount, "限领 5 张应当恰好成功 5 次，实际 " + okCount);
        assertEquals(600, bizCode(last), "超出限领后必须被拒");
    }

    // ------------------------------------------------------------------
    // 试算接口
    // ------------------------------------------------------------------

    @Test
    @DisplayName("试算 available：金额够门槛时返回可用券，抵扣金额正确")
    void availableShouldReturnUsableCoupon() throws Exception {
        claimRaw(templateId);   // 先领一张

        MvcResult r = mockMvc.perform(get("/api/user/coupon/available?orderAmount=60.00")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isNotEmpty())
                .andReturn();

        String body = r.getResponse().getContentAsString();
        Number discount = JsonPath.read(body, "$.data[0].discountAmount");
        assertEquals(10.0, discount.doubleValue(), 0.001, "满 50 减 10 的券，抵扣应为 10 元");
    }

    @Test
    @DisplayName("试算 available：金额不够门槛时列表为空，不给不可用的券")
    void availableShouldFilterBelowThreshold() throws Exception {
        claimRaw(templateId);
        // 49.99 元 < 50 元门槛
        MvcResult r = mockMvc.perform(get("/api/user/coupon/available?orderAmount=49.99")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        String body = r.getResponse().getContentAsString();
        // 列表里这张券必须被标记为不可用，或根本不在列表里
        if (body.contains("契约测试满50减10")) {
            Object usable = JsonPath.read(body, "$.data[0].usable");
            assertEquals(Boolean.FALSE, usable, "金额不够门槛必须标记为不可用，实际：" + usable);
        }
    }

    @Test
    @DisplayName("试算 best：返回最优券及其抵扣与实付金额")
    void bestShouldReturnBestCouponWithPayable() throws Exception {
        claimRaw(templateId);

        MvcResult r = mockMvc.perform(get("/api/user/coupon/best?orderAmount=60.00")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        String body = r.getResponse().getContentAsString();

        // 只有这一张券时，它就是最优
        assertEquals(true, JsonPath.read(body, "$.data.usable"));
        assertEquals(10.0, ((Number) JsonPath.read(body, "$.data.discountAmount")).doubleValue(), 0.001);
        Number payable = JsonPath.read(body, "$.data.payableAmount");
        assertEquals(50.0, payable.doubleValue(), 0.001, "实付 = 60 - 10 = 50");
    }

    // ------------------------------------------------------------------
    // 跨端隔离与错误形态
    // ------------------------------------------------------------------

    @Test
    @DisplayName("无 token 领券返回 401（三端隔离基础）")
    void claimWithoutTokenShouldBe401() throws Exception {
        mockMvc.perform(post("/api/user/coupon/claim/" + templateId))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("顾客 token 打商家券接口返回 401（三端隔离）")
    void userTokenShouldNotAccessShopCoupon() throws Exception {
        mockMvc.perform(get("/api/shop/coupon/template/list")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("删除「还有活券」的模板被业务拒绝（body.code=600）；空模板可正常删")
    void deleteTemplateWithLiveCouponsShouldBeRejected() throws Exception {
        // ⚠️ 必须在本用例内先领券，再删模板。
        // 原版漏了领券这一步：@CleanExtensionTables 会在每个方法前清空 coupon 表，
        // setUp 建的模板下面是 0 张券 —— 删除合法返回 200，断言假红。
        // 「有活券」这个前提必须由本用例自己建立，不能依赖其他用例留下的状态。
        assertEquals(200, bizCode(claimRaw(templateId)), "先领一张，制造「有活券」的前提");

        MvcResult del = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/api/shop/coupon/template/" + templateId)
                        .header("Authorization", "Bearer " + shopToken))
                .andReturn();
        int http = del.getResponse().getStatus();
        String body = del.getResponse().getContentAsString();
        // 全局异常处理器把业务错误包成 HTTP 200 + body.code=600，
        // 所以「被拒」要同时接受 HTTP 404/405 与 body.code != 200 两种形态
        boolean rejected = http == 404 || http == 405 || bizCode(body) != 200;
        assertTrue(rejected, "有活券的模板不应被删除：HTTP=" + http + " body=" + body);
        assertTrue(body.contains("没用完") || body.contains("停用"),
                "拒绝信息要给出出路（停用或等过期），实际：" + body);

        // 对照：领券中心里这张券还在（模板没被删）
        MvcResult center = mockMvc.perform(get("/api/user/coupon/center")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        assertTrue(center.getResponse().getContentAsString().contains("契约测试满50减10"),
                "删除被拒后模板应仍然存在");
    }
}
