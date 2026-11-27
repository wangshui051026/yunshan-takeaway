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

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * W4：后台菜品审核（只读）。
 *
 * <p>重点是「只读」这条：后台能看，但**没有任何写接口**，写权限归商家端独占（N-D04）。
 */
@SpringBootTest
@AutoConfigureMockMvc
class AdminDishReviewTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private String adminToken;

    @BeforeEach
    void setUp() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/admin/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"123456\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        adminToken = JsonPath.read(result.getResponse().getContentAsString(), "$.data.token");
    }

    private MockHttpServletRequestBuilder with(MockHttpServletRequestBuilder builder) {
        return builder.header("Authorization", "Bearer " + adminToken);
    }

    @Test
    @DisplayName("列表带分类名、口味、销量；分类选项走后台自己的接口")
    void listAndCategories() throws Exception {
        MvcResult list = mockMvc.perform(with(get("/api/admin/dish/list")))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode dishes = objectMapper.readTree(list.getResponse().getContentAsString()).get("data");
        assertTrue(dishes.size() > 0, "演示库应有菜品");

        JsonNode first = dishes.get(0);
        assertTrue(first.has("categoryName"), "审核页要能直接看到分类名");
        assertTrue(first.has("flavors"), "没有口味时应给空数组");
        assertTrue(first.get("soldCount").asInt() >= 0);

        mockMvc.perform(with(get("/api/admin/dish/categories")))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray());
    }

    @Test
    @DisplayName("按分类与关键字过滤")
    void filters() throws Exception {
        MvcResult list = mockMvc.perform(with(get("/api/admin/dish/list")))
                .andReturn();
        JsonNode first = objectMapper.readTree(list.getResponse().getContentAsString()).get("data").get(0);
        long categoryId = first.get("categoryId").asLong();
        String name = first.get("name").asText();

        MvcResult filtered = mockMvc.perform(with(get("/api/admin/dish/list?categoryId=" + categoryId)))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        for (JsonNode dish : objectMapper.readTree(filtered.getResponse().getContentAsString()).get("data")) {
            assertTrue(dish.get("categoryId").asLong() == categoryId);
        }

        mockMvc.perform(with(get("/api/admin/dish/list?keyword=" + name)))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data[0].name").value(name));
    }

    @Test
    @DisplayName("只读：没有写接口；商家 / 用户令牌打不进来")
    void readOnlyAndIsolation() throws Exception {
        // 后台没有 POST /api/admin/dish —— 405 或 404 都算对（不同容器表现不同）
        int code = mockMvc.perform(with(post("/api/admin/dish")))
                .andReturn().getResponse().getStatus();
        assertTrue(code == 405 || code == 404, "后台不应有新增菜品的入口，实际状态 " + code);

        String shopToken = JsonPath.read(mockMvc.perform(post("/api/shop/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"shop01\",\"password\":\"123456\"}"))
                .andReturn().getResponse().getContentAsString(), "$.data.token");
        mockMvc.perform(get("/api/admin/dish/list").header("Authorization", "Bearer " + shopToken))
                .andExpect(status().isUnauthorized());
    }
}
