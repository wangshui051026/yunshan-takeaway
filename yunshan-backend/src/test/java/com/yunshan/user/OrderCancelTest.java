package com.yunshan.user;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * 顾客主动取消（W2）：只允许 1 → 6，且只能取消自己的单。
 */
@SpringBootTest
@AutoConfigureMockMvc
@com.yunshan.testsupport.CleanExtensionTables
class OrderCancelTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("待付款订单可取消：状态 1 → 6，取消原因落库")
    void cancelUnpaidShouldBecomeCancelled() throws Exception {
        String token = login("13800138000");
        long orderId = submit(token);

        mockMvc.perform(post("/api/user/order/" + orderId + "/cancel")
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.status").value(6));

        mockMvc.perform(get("/api/user/order/" + orderId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.order.status").value(6))
                .andExpect(jsonPath("$.data.order.cancelReason").value("顾客主动取消"));
    }

    @Test
    @DisplayName("重复取消 / 已支付取消：都被拒绝且说明原因")
    void cancelTwiceOrPaidShouldBeRejected() throws Exception {
        String token = login("13800138000");
        long orderId = submit(token);
        mockMvc.perform(post("/api/user/order/" + orderId + "/cancel")
                .header("Authorization", "Bearer " + token)).andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(post("/api/user/order/" + orderId + "/cancel")
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(600))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("不可取消")));

        // 已支付的单不能被顾客直接取消，要引导走商家退款
        long paidId = submit(token);
        mockMvc.perform(post("/api/user/order/" + paidId + "/pay")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"payMethod\":1}"))
                .andExpect(jsonPath("$.code").value(200));
        mockMvc.perform(post("/api/user/order/" + paidId + "/cancel")
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(600))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("商家退款")));
    }

    @Test
    @DisplayName("不能取消别人的订单")
    void cannotCancelOthersOrder() throws Exception {
        String owner = login("13800138000");
        long orderId = submit(owner);

        String stranger = login("13900139000");
        mockMvc.perform(post("/api/user/order/" + orderId + "/cancel")
                        .header("Authorization", "Bearer " + stranger))
                .andExpect(jsonPath("$.code").value(403));

        // 原单仍在待付款，说明越权请求没有产生任何副作用
        mockMvc.perform(get("/api/user/order/" + orderId)
                        .header("Authorization", "Bearer " + owner))
                .andExpect(jsonPath("$.data.order.status").value(1));
    }

    private String login(String phone) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/user/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + phone + "\",\"code\":\"1234\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.token");
    }

    private long submit(String token) throws Exception {
        String body = "{\"items\":[{\"dishId\":17,\"number\":1}],"
                + "\"idempotencyKey\":\"cancel-test-" + UUID.randomUUID() + "\"}";
        MvcResult result = mockMvc.perform(post("/api/user/order/submit")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .get("data").get("orderId").asLong();
    }
}
