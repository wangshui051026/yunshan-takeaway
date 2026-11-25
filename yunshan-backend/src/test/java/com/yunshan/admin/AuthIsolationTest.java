package com.yunshan.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import com.yunshan.security.Audience;
import com.yunshan.security.JwtTokenProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 三端账号隔离（红线）：用户令牌不能进商家端，商家令牌不能进用户端，无令牌一律 401。
 */
@SpringBootTest
@AutoConfigureMockMvc
class AuthIsolationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @Test
    @DisplayName("无令牌访问受保护接口 → 401")
    void noTokenShouldBeRejected() throws Exception {
        mockMvc.perform(get("/api/user/cart/list"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));
        mockMvc.perform(get("/api/shop/order/list"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("用户令牌访问商家接口 → 401（跨端必须被拦）")
    void userTokenCannotAccessShopApi() throws Exception {
        String userToken = loginUser();
        mockMvc.perform(get("/api/shop/order/list").header("Authorization", "Bearer " + userToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));
    }

    @Test
    @DisplayName("商家令牌访问用户接口 → 401")
    void shopTokenCannotAccessUserApi() throws Exception {
        String shopToken = loginShop();
        mockMvc.perform(get("/api/user/cart/list").header("Authorization", "Bearer " + shopToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("伪造令牌 / 篡改内容 → 401")
    void tamperedTokenShouldBeRejected() throws Exception {
        String userToken = loginUser();
        String tampered = userToken.substring(0, userToken.length() - 3) + "abc";
        mockMvc.perform(get("/api/user/cart/list").header("Authorization", "Bearer " + tampered))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/user/cart/list").header("Authorization", "Bearer not-a-jwt"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("后台受众令牌同样不能串到用户端")
    void adminTokenIsolatedFromUserApi() throws Exception {
        String adminToken = jwtTokenProvider.createToken(Audience.ADMIN, 1L, 1);
        mockMvc.perform(get("/api/user/cart/list").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/shop/order/list").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isUnauthorized());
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
