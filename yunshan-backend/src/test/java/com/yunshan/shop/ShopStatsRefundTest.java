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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * W3：商家主动退款（2/3/4 → 7）与经营统计口径。
 *
 * <p>统计口径的核心断言：<b>退款单不进营业额</b>。这条如果错了，
 * 商家对账永远差一截，而且没人能一眼看出来。
 */
@SpringBootTest
@AutoConfigureMockMvc
@com.yunshan.testsupport.CleanExtensionTables
class ShopStatsRefundTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private String shopToken;
    private String userToken;
    private int seq;

    @BeforeEach
    void setUp() throws Exception {
        shopToken = login("/api/shop/auth/login", "{\"username\":\"shop01\",\"password\":\"123456\"}");
        userToken = login("/api/user/auth/login", "{\"phone\":\"13800138000\",\"code\":\"1234\"}");
        seq = (int) (System.currentTimeMillis() % 100000);
    }

    @Test
    @DisplayName("退款：待接单 / 已接单 / 派送中都能退；已完成与重复退款拒绝")
    void refundCoversPaidStates() throws Exception {
        // 2 待接单 → 7
        long pending = paidOrder();
        refund(pending, "菜卖完了").andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.status").value(7));
        refund(pending, "再点一次").andExpect(jsonPath("$.code").value(600));

        // 3 已接单 → 7
        long accepted = paidOrder();
        action(accepted, "accept").andExpect(jsonPath("$.data.status").value(3));
        refund(accepted, "厨房设备坏了").andExpect(jsonPath("$.data.status").value(7));

        // 4 派送中 → 7
        long delivering = paidOrder();
        action(delivering, "accept");
        action(delivering, "deliver").andExpect(jsonPath("$.data.status").value(4));
        refund(delivering, "骑手事故").andExpect(jsonPath("$.data.status").value(7));

        // 5 已完成 → 不可退（要退得走线下或后台介入）
        long completed = paidOrder();
        action(completed, "accept");
        action(completed, "deliver");
        action(completed, "complete").andExpect(jsonPath("$.data.status").value(5));
        refund(completed, "想退").andExpect(jsonPath("$.code").value(600))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("只有待接单")));
    }

    @Test
    @DisplayName("统计：趋势天数补齐、金额非负、排行不超过 5 条、退款单不计入营业额")
    void statsShapeAndRefundExcluded() throws Exception {
        BigDecimal before = todayAmount();

        long orderId = paidOrder();          // 4 元上下的一单
        BigDecimal afterPay = todayAmount();
        assertTrue(afterPay.compareTo(before) > 0, "支付后今日营业额应增加");

        refund(orderId, "统计口径验证")
                .andExpect(jsonPath("$.data.status").value(7));
        BigDecimal afterRefund = todayAmount();
        assertEquals(0, afterRefund.compareTo(before), "退款后今日营业额应回到退款前的值");

        JsonNode data = stats(14);
        assertEquals(14, data.get("trend").size(), "趋势必须按天数补齐");
        for (JsonNode point : data.get("trend")) {
            assertTrue(point.get("amount").decimalValue().compareTo(BigDecimal.ZERO) >= 0);
            assertTrue(point.get("date").asText().length() == 10);
        }
        assertTrue(data.get("topDishes").size() <= 5);
        assertTrue(data.get("summary").get("pending").asInt() >= 0);

        // 分类占比：有销量时总和应接近 100
        JsonNode shares = data.get("categoryShare");
        if (shares.size() > 0) {
            double sum = 0;
            for (JsonNode share : shares) {
                sum += share.get("percent").asDouble();
            }
            assertTrue(Math.abs(sum - 100) < 0.5, "分类占比总和应约等于 100，实际 " + sum);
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

    /** 下一笔已支付订单，返回 orderId。 */
    private long paidOrder() throws Exception {
        String key = "w3-" + seq + "-" + (++seq);
        MvcResult sub = mockMvc.perform(withToken(post("/api/user/order/submit"), userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[{\"dishId\":1,\"number\":1}],\"idempotencyKey\":\"" + key + "\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        long orderId = objectMapper.readTree(sub.getResponse().getContentAsString())
                .get("data").get("orderId").asLong();
        mockMvc.perform(withToken(post("/api/user/order/" + orderId + "/pay"), userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"payMethod\":1}"))
                .andExpect(jsonPath("$.code").value(200));
        return orderId;
    }

    private org.springframework.test.web.servlet.ResultActions action(long orderId, String name) throws Exception {
        return mockMvc.perform(withToken(post("/api/shop/order/" + orderId + "/" + name), shopToken))
                .andExpect(jsonPath("$.code").value(200));
    }

    private org.springframework.test.web.servlet.ResultActions refund(long orderId, String reason) throws Exception {
        return mockMvc.perform(withToken(post("/api/shop/order/" + orderId + "/refund"), shopToken)
                .param("reason", reason));
    }

    private JsonNode stats(int days) throws Exception {
        MvcResult result = mockMvc.perform(withToken(get("/api/shop/stats/overview?days=" + days), shopToken))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("data");
    }

    private BigDecimal todayAmount() throws Exception {
        return stats(7).get("summary").get("todayAmount").decimalValue();
    }
}
