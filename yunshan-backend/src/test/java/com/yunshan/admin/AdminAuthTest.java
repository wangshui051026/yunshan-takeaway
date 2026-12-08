package com.yunshan.admin;

import com.fasterxml.jackson.databind.JsonNode;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 后台登录与总览（W1 最后一块）。
 *
 * <p>覆盖：正确口令签发 admin 令牌、错误口令拒绝、无令牌拒绝、三端令牌不能进后台、
 * 总览结构完整（7 态 / 7 天 / 4 个 KPI）。
 */
@SpringBootTest
@AutoConfigureMockMvc
class AdminAuthTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("管理员登录 → 签发 admin 受众令牌，带 role")
    void adminLoginShouldReturnAdminAudience() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/admin/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"123456\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.audience").value("admin"))
                .andExpect(jsonPath("$.data.name").value("系统管理员"))
                .andExpect(jsonPath("$.data.role").value(1))
                .andReturn();

        String token = JsonPath.read(result.getResponse().getContentAsString(), "$.data.token");
        assertTrue(token != null && token.split("\\.").length == 3, "应返回三段式 JWT");
    }

    @Test
    @DisplayName("错误口令 → 401，且不暴露账号是否存在")
    void wrongPasswordShouldBeRejected() throws Exception {
        mockMvc.perform(post("/api/admin/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"wrong-pass\"}"))
                .andExpect(jsonPath("$.code").value(401))
                .andExpect(jsonPath("$.msg").value("用户名或密码错误"));

        mockMvc.perform(post("/api/admin/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"nobody-here\",\"password\":\"123456\"}"))
                .andExpect(jsonPath("$.code").value(401))
                .andExpect(jsonPath("$.msg").value("用户名或密码错误"));
    }

    @Test
    @DisplayName("空字段 → 参数校验拦住（400）")
    void blankFieldsShouldFailValidation() throws Exception {
        mockMvc.perform(post("/api/admin/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"\",\"password\":\"\"}"))
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    @DisplayName("总览：无令牌 401，用户令牌 / 商家令牌同样 401")
    void overviewRequiresAdminToken() throws Exception {
        mockMvc.perform(get("/api/admin/overview"))
                .andExpect(status().isUnauthorized());

        String userToken = loginUser();
        mockMvc.perform(get("/api/admin/overview").header("Authorization", "Bearer " + userToken))
                .andExpect(status().isUnauthorized());

        String shopToken = loginShop();
        mockMvc.perform(get("/api/admin/overview").header("Authorization", "Bearer " + shopToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("总览：管理员令牌可读，结构完整（7 态 / 7 天 / 4 个 KPI）")
    void overviewShouldBeCompleteForAdmin() throws Exception {
        String token = loginAdmin();
        MvcResult result = mockMvc.perform(get("/api/admin/overview")
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();

        JsonNode data = objectMapper.readTree(result.getResponse().getContentAsString()).get("data");

        // 7 态固定输出，缺哪个前端就会少一行
        JsonNode statuses = data.get("statuses");
        assertEquals(7, statuses.size(), "状态分布应输出 7 项");
        for (int i = 0; i < 7; i++) {
            assertEquals(i + 1, statuses.get(i).get("status").asInt(), "状态应按 1→7 升序");
            assertTrue(statuses.get(i).hasNonNull("statusText"), "每个状态都要带中文名");
        }

        // 7 天补零，前端不用自己兜底
        assertEquals(7, data.get("trend").size(), "趋势应补齐 7 天");

        JsonNode summary = data.get("summary");
        for (String field : new String[]{"todayOrders", "todayPaidAmount", "waitingAccept",
                "todayNewUsers", "totalOrders", "totalPaidAmount"}) {
            assertTrue(summary.hasNonNull(field), "summary 缺字段：" + field);
        }
    }

    private String loginAdmin() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/admin/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"123456\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.token");
    }

    private String loginUser() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/user/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"13800138000\",\"code\":\"1234\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.token");
    }

    private String loginShop() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/shop/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"shop01\",\"password\":\"123456\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.token");
    }
}
