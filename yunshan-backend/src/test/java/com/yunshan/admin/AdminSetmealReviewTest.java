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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 后台套餐审核（W5）：<b>只读</b>。
 *
 * <p>与 W4-C 的菜品审核同一把锁：后台能看，但没有写接口（N-D04）。
 * 一旦后台能改套餐价，商家就会怀疑自己的套餐为什么自己变了。
 */
@SpringBootTest
@AutoConfigureMockMvc
class AdminSetmealReviewTest {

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
    @DisplayName("列表带分类名、内含件数、单品合计与优惠额；分类选项走后台自己的接口")
    void listCarriesReviewFields() throws Exception {
        MvcResult list = mockMvc.perform(with(get("/api/admin/setmeal/list")))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode setmeals = objectMapper.readTree(list.getResponse().getContentAsString()).get("data");
        assertTrue(setmeals.size() > 0, "演示库应有套餐");

        JsonNode first = setmeals.get(0);
        assertTrue(first.has("categoryName"), "审核项要能直接看到分类名");
        assertTrue(first.has("dishKinds"), "要知道套餐里有几道菜");
        assertTrue(first.has("originalPrice"), "单品合计用于判断是否亏本卖");
        assertTrue(first.has("discount"), "优惠额是审核的重点字段");
        assertTrue(first.get("soldCount").asInt() >= 0);
        assertTrue(first.has("dishes"), "内含清单要下发");

        // 分类选项：后台令牌打不了 /api/shop/**，所以必须有自己的
        MvcResult cats = mockMvc.perform(with(get("/api/admin/setmeal/categories")))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray())
                .andReturn();
        JsonNode categories = objectMapper.readTree(cats.getResponse().getContentAsString()).get("data");
        for (JsonNode category : categories) {
            assertEquals(2, category.get("type").asInt(), "套餐分类必须全是 type=2");
        }
    }

    @Test
    @DisplayName("按分类与关键字过滤")
    void filters() throws Exception {
        MvcResult list = mockMvc.perform(with(get("/api/admin/setmeal/list"))).andReturn();
        JsonNode first = objectMapper.readTree(list.getResponse().getContentAsString())
                .get("data").get(0);

        mockMvc.perform(with(get("/api/admin/setmeal/list?categoryId=" + first.get("categoryId").asLong())))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data[0].categoryId").value(first.get("categoryId").asLong()));

        mockMvc.perform(with(get("/api/admin/setmeal/list?keyword=" + first.get("name").asText())))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data[0].name").value(first.get("name").asText()));
    }

    @Test
    @DisplayName("只读：没有 POST / PUT / DELETE 写接口")
    void noWriteEndpoints() throws Exception {
        // 后台没有任何套餐写入口 —— 405 或 404 都算过（取决于 Spring 的路径匹配顺序）
        int created = mockMvc.perform(with(post("/api/admin/setmeal"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"后台不该能建套餐\",\"categoryId\":7,\"price\":1,"
                                + "\"dishes\":[{\"dishId\":1,\"copies\":1}]}"))
                .andReturn().getResponse().getStatus();
        assertTrue(created == 405 || created == 404,
                "后台不该有新增套餐接口，实际状态 " + created);

        int updated = mockMvc.perform(with(put("/api/admin/setmeal/1"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"后台不该能改套餐\",\"categoryId\":7,\"price\":1,"
                                + "\"dishes\":[{\"dishId\":1,\"copies\":1}]}"))
                .andReturn().getResponse().getStatus();
        assertTrue(updated == 405 || updated == 404,
                "后台不该有编辑套餐接口，实际状态 " + updated);

        int deleted = mockMvc.perform(with(delete("/api/admin/setmeal/1")))
                .andReturn().getResponse().getStatus();
        assertTrue(deleted == 405 || deleted == 404,
                "后台不该有删除套餐接口，实际状态 " + deleted);
    }

    @Test
    @DisplayName("跨端隔离：商家/顾客令牌打后台套餐接口一律 401")
    void crossAudienceRejected() throws Exception {
        MvcResult shop = mockMvc.perform(post("/api/shop/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"shop01\",\"password\":\"123456\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        String shopToken = JsonPath.read(shop.getResponse().getContentAsString(), "$.data.token");

        mockMvc.perform(get("/api/admin/setmeal/list").header("Authorization", "Bearer " + shopToken))
                .andExpect(status().isUnauthorized());

        MvcResult user = mockMvc.perform(post("/api/user/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"13800138000\",\"code\":\"1234\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        String userToken = JsonPath.read(user.getResponse().getContentAsString(), "$.data.token");

        mockMvc.perform(get("/api/admin/setmeal/list").header("Authorization", "Bearer " + userToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("审核价值：能看出「亏本卖」的套餐（优惠额为负）")
    void canSpotNegativeDiscount() throws Exception {
        MvcResult list = mockMvc.perform(with(get("/api/admin/setmeal/list"))).andReturn();
        JsonNode setmeals = objectMapper.readTree(list.getResponse().getContentAsString()).get("data");

        // 种子里两个套餐都该是省钱的（保存时已拦负优惠），这里断言这条不变量
        for (JsonNode setmeal : setmeals) {
            BigDecimal discount = setmeal.get("discount").decimalValue();
            assertTrue(discount.compareTo(BigDecimal.ZERO) >= 0,
                    "套餐「" + setmeal.get("name").asText() + "」的优惠额为负，说明它比单点还贵");
        }
    }
}
