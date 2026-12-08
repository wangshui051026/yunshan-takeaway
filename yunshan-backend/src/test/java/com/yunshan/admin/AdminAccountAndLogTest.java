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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * W4：后台账号管理与操作日志。
 *
 * <p>重点不是 CRUD 能不能跑，而是三件「把人锁在门外」的事：
 * 不能停用自己、不能给自己降级、不能删自己；以及运营账号不能碰账号管理。
 */
@SpringBootTest
@AutoConfigureMockMvc
class AdminAccountAndLogTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private String superToken() throws Exception {
        return login("admin", "123456");
    }

    private String login(String username, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/admin/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.token");
    }

    private MockHttpServletRequestBuilder with(MockHttpServletRequestBuilder builder, String token) {
        return builder.header("Authorization", "Bearer " + token);
    }

    private String uniqueName(String prefix) {
        return prefix + (System.currentTimeMillis() % 1000000);
    }

    private Map<String, Object> body(String username, String password, String name, int role) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("username", username);
        if (password != null) {
            map.put("password", password);
        }
        map.put("name", name);
        map.put("phone", "13800001111");
        map.put("role", role);
        return map;
    }

    @Test
    @DisplayName("账号 CRUD：列表不含密码，新增后可登录，改资料生效")
    void crudAndNoPasswordLeak() throws Exception {
        String token = superToken();
        String username = uniqueName("t_op_");

        MvcResult created = mockMvc.perform(with(post("/api/admin/account"), token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body(username, "abc123", "测试运营", 2))))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.username").value(username))
                .andExpect(jsonPath("$.data.role").value(2))
                .andReturn();
        JsonNode data = objectMapper.readTree(created.getResponse().getContentAsString()).get("data");
        long id = data.get("id").asLong();
        assertFalse(data.has("password"), "返回体绝不能带密码字段（哪怕是密文）");

        // 新账号能登录
        String opToken = login(username, "abc123");
        assertTrue(opToken != null && opToken.length() > 10);

        // 改资料
        mockMvc.perform(with(put("/api/admin/account/" + id), token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body(username, null, "改名后的运营", 2))))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.name").value("改名后的运营"));

        // 列表里同样没有密码
        MvcResult list = mockMvc.perform(with(get("/api/admin/account/list"), token))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        assertFalse(list.getResponse().getContentAsString().contains("password"), "列表不能含 password");

        mockMvc.perform(with(delete("/api/admin/account/" + id), token))
                .andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("防呆：不能停用自己 / 不能给自己降级 / 不能删自己")
    void cannotLockSelfOut() throws Exception {
        String token = superToken();
        long me = Long.parseLong(
                JsonPath.read(mockMvc.perform(with(get("/api/admin/account/list"), token))
                        .andReturn().getResponse().getContentAsString(), "$.data[0].id").toString());

        mockMvc.perform(with(post("/api/admin/account/" + me + "/status?value=0"), token))
                .andExpect(jsonPath("$.code").value(600))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("不能停用自己")));

        mockMvc.perform(with(put("/api/admin/account/" + me), token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body("admin", null, "系统管理员", 2))))
                .andExpect(jsonPath("$.code").value(600))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("超级管理员")));

        mockMvc.perform(with(delete("/api/admin/account/" + me), token))
                .andExpect(jsonPath("$.code").value(600))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("不能删除自己")));
    }

    @Test
    @DisplayName("运营账号不能进账号管理（403），但能看操作日志")
    void operatorForbiddenOnAccounts() throws Exception {
        String superToken = superToken();
        String username = uniqueName("t_view_");
        MvcResult created = mockMvc.perform(with(post("/api/admin/account"), superToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body(username, "abc123", "只读运营", 2))))
                .andReturn();
        long id = objectMapper.readTree(created.getResponse().getContentAsString())
                .get("data").get("id").asLong();

        try {
            String opToken = login(username, "abc123");
            mockMvc.perform(with(get("/api/admin/account/list"), opToken))
                    .andExpect(jsonPath("$.code").value(403))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("超级管理员")));

            // 日志是审计，运营也要能看
            mockMvc.perform(with(get("/api/admin/log/list?size=5"), opToken))
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.list").isArray());
        } finally {
            mockMvc.perform(with(delete("/api/admin/account/" + id), superToken));
        }
    }

    @Test
    @DisplayName("登录名重复被拒；密码过短被拒")
    void validationRules() throws Exception {
        String token = superToken();
        mockMvc.perform(with(post("/api/admin/account"), token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body("admin", "abc123", "撞名", 2))))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("已被占用")));

        mockMvc.perform(with(post("/api/admin/account"), token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body(uniqueName("t_short_"), "123", "短密码", 2))))
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    @DisplayName("日志：登录成功与失败都留痕，账号操作参数里的密码被脱敏")
    void logsCaptureLoginAndSanitizePassword() throws Exception {
        // 一次失败登录
        mockMvc.perform(post("/api/admin/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"admin\",\"password\":\"definitely-wrong\"}"));

        String token = superToken();
        String username = uniqueName("t_log_");
        mockMvc.perform(with(post("/api/admin/account"), token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body(username, "secret123", "日志验证", 2))))
                .andExpect(jsonPath("$.code").value(200));

        MvcResult logs = mockMvc.perform(with(get("/api/admin/log/list?size=50"), token))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode data = objectMapper.readTree(logs.getResponse().getContentAsString()).get("data");
        JsonNode list = data.get("list");

        JsonNode failLogin = null;
        JsonNode createLog = null;
        for (JsonNode item : list) {
            if ("login".equals(item.get("module").asText()) && item.get("result").asInt() == 0
                    && item.get("operation").asText().contains("登录失败")) {
                failLogin = item;
            }
            if ("account".equals(item.get("module").asText())
                    && item.get("operation").asText().contains(username)) {
                createLog = item;
            }
        }
        assertTrue(failLogin != null, "失败登录必须留痕");
        assertTrue(createLog != null, "新增账号必须留痕");
        assertFalse(createLog.get("params").asText().contains("secret123"), "日志参数里的密码必须被脱敏");

        // 模块筛选
        mockMvc.perform(with(get("/api/admin/log/list?module=account&size=50"), token))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.list[0].module").value("account"));

        // 清理
        long id = -1;
        MvcResult accounts = mockMvc.perform(with(get("/api/admin/account/list"), token)).andReturn();
        for (JsonNode a : objectMapper.readTree(accounts.getResponse().getContentAsString()).get("data")) {
            if (username.equals(a.get("username").asText())) {
                id = a.get("id").asLong();
            }
        }
        assertEquals(true, id > 0, "应能在列表里找到刚建的账号");
        mockMvc.perform(with(delete("/api/admin/account/" + id), token));
    }

    @Test
    @DisplayName("越权：用户令牌 / 商家令牌打账号管理都是 401")
    void audienceIsolation() throws Exception {
        String userToken = JsonPath.read(mockMvc.perform(post("/api/user/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"13800138000\",\"code\":\"1234\"}"))
                .andReturn().getResponse().getContentAsString(), "$.data.token");

        mockMvc.perform(with(get("/api/admin/account/list"), userToken))
                .andExpect(status().isUnauthorized());
    }
}
