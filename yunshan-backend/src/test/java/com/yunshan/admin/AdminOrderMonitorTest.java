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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * W4：后台订单监控（只读）。
 *
 * <p>关注三件事：分页与筛选真的生效、7 态分布永远给满 7 项、
 * 以及后台不能越权去改商家订单（本模块只提供 GET）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@com.yunshan.testsupport.CleanExtensionTables
class AdminOrderMonitorTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private String adminToken;

    @BeforeEach
    void setUp() throws Exception {
        adminToken = login();
    }

    private String login() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/admin/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"123456\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.token");
    }

    private MockHttpServletRequestBuilder with(MockHttpServletRequestBuilder builder) {
        return builder.header("Authorization", "Bearer " + adminToken);
    }

    private JsonNode data(String url) throws Exception {
        MvcResult result = mockMvc.perform(with(get(url)))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("data");
    }

    @Test
    @DisplayName("列表：分页字段齐全，状态分布固定 7 项（缺项补 0）")
    void listShape() throws Exception {
        JsonNode data = data("/api/admin/order/list?size=5");
        assertTrue(data.get("total").asInt() > 0, "演示库应有订单");
        assertEquals(5, data.get("size").asInt());
        assertTrue(data.get("list").size() <= 5);
        assertTrue(data.get("pages").asInt() >= 1);

        JsonNode counts = data.get("statusCounts");
        assertEquals(7, counts.size(), "7 态必须固定给满，前端分布条才不会塌");
        for (int i = 0; i < 7; i++) {
            assertEquals(i + 1, counts.get(i).get("status").asInt());
            assertTrue(counts.get(i).get("statusText").asText().length() > 0);
            assertTrue(counts.get(i).get("count").asInt() >= 0);
        }

        // 按时间倒序：第一笔不早于第二笔
        JsonNode list = data.get("list");
        if (list.size() >= 2) {
            String first = list.get(0).get("orderTime").asText();
            String second = list.get(1).get("orderTime").asText();
            assertTrue(first.compareTo(second) >= 0, "监控页应按下单时间倒序，实际 " + first + " < " + second);
        }
    }

    @Test
    @DisplayName("筛选：按状态只出该状态；按单号/收货人能搜到")
    void filters() throws Exception {
        JsonNode completed = data("/api/admin/order/list?status=5&size=50");
        for (JsonNode order : completed.get("list")) {
            assertEquals(5, order.get("status").asInt());
        }

        // 拿列表里的第一笔，用它的单号和收货人各搜一次
        JsonNode any = data("/api/admin/order/list?size=1");
        JsonNode sample = any.get("list").get(0);
        String number = sample.get("number").asText();
        String consignee = sample.get("consignee").asText();

        JsonNode byNumber = data("/api/admin/order/list?keyword=" + number);
        assertEquals(1, byNumber.get("total").asInt(), "单号是唯一的");

        JsonNode byName = data("/api/admin/order/list?keyword=" + consignee);
        assertTrue(byName.get("total").asInt() >= 1, "按收货人应能搜到");
    }

    @Test
    @DisplayName("详情：含中文状态与明细；不存在返回 404")
    void detail() throws Exception {
        JsonNode list = data("/api/admin/order/list?size=1");
        long id = list.get("list").get(0).get("id").asLong();

        JsonNode detail = data("/api/admin/order/" + id);
        assertTrue(detail.get("statusText").asText().length() > 0);
        assertEquals(id, detail.get("order").get("id").asLong());
        assertTrue(detail.get("details").size() > 0, "有订单就该有明细");

        mockMvc.perform(with(get("/api/admin/order/99999999")))
                .andExpect(jsonPath("$.code").value(404));
    }

    @Test
    @DisplayName("越权：用户 / 商家令牌打后台订单接口都是 401")
    void isolation() throws Exception {
        String userToken = JsonPath.read(mockMvc.perform(post("/api/user/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"13800138000\",\"code\":\"1234\"}"))
                .andReturn().getResponse().getContentAsString(), "$.data.token");
        String shopToken = JsonPath.read(mockMvc.perform(post("/api/shop/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"shop01\",\"password\":\"123456\"}"))
                .andReturn().getResponse().getContentAsString(), "$.data.token");

        mockMvc.perform(get("/api/admin/order/list").header("Authorization", "Bearer " + userToken))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/admin/order/list").header("Authorization", "Bearer " + shopToken))
                .andExpect(status().isUnauthorized());
    }
}
