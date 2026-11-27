package com.yunshan.user;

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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * 收货地址增删改（W2）：默认地址唯一、越权拦截、字段校验、删除后自动补默认。
 *
 * <p>用独立手机号（13700137000）跑，避免污染演示账号 13800138000 的地址。
 */
@SpringBootTest
@AutoConfigureMockMvc
class AddressCrudTest {

    private static final String PHONE = "13700137000";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private String token;

    @BeforeEach
    void setUp() throws Exception {
        MvcResult login = mockMvc.perform(post("/api/user/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + PHONE + "\",\"code\":\"1234\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        token = JsonPath.read(login.getResponse().getContentAsString(), "$.data.token");

        // 每个用例从空列表开始
        for (JsonNode item : list()) {
            mockMvc.perform(auth(delete("/api/user/address/" + item.get("id").asLong())));
        }
    }

    @Test
    @DisplayName("新增：第一条自动成为默认，第二条默认不抢")
    void createShouldKeepSingleDefault() throws Exception {
        long first = create("张三", "13700137001", "科技园南路 8 号", 0);
        long second = create("李四", "13700137002", "莲花路 66 号", 0);

        JsonNode list = list();
        assertEquals(2, list.size());
        assertEquals(first, list.get(0).get("id").asLong(), "默认地址排最前");
        assertTrue(list.get(0).get("isDefault").asInt() == 1, "第一条自动成默认");
        assertTrue(list.get(1).get("isDefault").asInt() == 0, "第二条不抢默认");
        assertEquals(second, list.get(1).get("id").asLong());
    }

    @Test
    @DisplayName("新增带 isDefault=1：旧默认被取消，始终只有一个默认")
    void createWithDefaultShouldReplaceOldDefault() throws Exception {
        long first = create("张三", "13700137001", "科技园南路 8 号", 0);
        long second = create("李四", "13700137002", "莲花路 66 号", 1);

        assertEquals(second, defaultId());
        assertEquals(1, countDefaults(), "默认地址必须唯一");
        assertTrue(first != second);
    }

    @Test
    @DisplayName("编辑：改字段；设默认后旧默认掉下来")
    void updateShouldWorkAndRespectDefault() throws Exception {
        long first = create("张三", "13700137001", "科技园南路 8 号", 0);
        long second = create("李四", "13700137002", "莲花路 66 号", 0);

        mockMvc.perform(auth(put("/api/user/address/" + second))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("李四四", "13700137009", "莲花路 88 号 1201", 1)))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.consignee").value("李四四"))
                .andExpect(jsonPath("$.data.phone").value("13700137009"))
                .andExpect(jsonPath("$.data.isDefault").value(1));

        assertEquals(second, defaultId());
        assertEquals(1, countDefaults());
        assertTrue(first != second);
    }

    @Test
    @DisplayName("删除默认地址：剩下最新的一条自动补位，不留空默认")
    void deleteDefaultShouldPromoteAnother() throws Exception {
        long first = create("张三", "13700137001", "科技园南路 8 号", 0);
        long second = create("李四", "13700137002", "莲花路 66 号", 1);
        assertEquals(second, defaultId());

        mockMvc.perform(auth(delete("/api/user/address/" + second)))
                .andExpect(jsonPath("$.code").value(200));

        JsonNode list = list();
        assertEquals(1, list.size());
        assertEquals(first, list.get(0).get("id").asLong());
        assertEquals(1, list.get(0).get("isDefault").asInt(), "删掉默认后必须有新默认");
    }

    @Test
    @DisplayName("字段校验：手机号格式、必填项")
    void invalidInputShouldBeRejected() throws Exception {
        mockMvc.perform(auth(post("/api/user/address"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("张三", "12345", "科技园南路 8 号", 0)))
                .andExpect(jsonPath("$.code").value(400))
                // 文案必须是纯中文，不能拼英文字段名
                .andExpect(jsonPath("$.msg").value("手机号格式不正确"));

        mockMvc.perform(auth(post("/api/user/address"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"consignee\":\"\",\"phone\":\"13700137001\",\"detail\":\"\"}"))
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    @DisplayName("越权：不能改、删、设默认别人的地址")
    void cannotTouchOthersAddress() throws Exception {
        long mine = create("张三", "13700137001", "科技园南路 8 号", 0);

        MvcResult other = mockMvc.perform(post("/api/user/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"13700137999\",\"code\":\"1234\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        String otherToken = JsonPath.read(other.getResponse().getContentAsString(), "$.data.token");

        mockMvc.perform(put("/api/user/address/" + mine).header("Authorization", "Bearer " + otherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("黑客", "13700137999", "改你的地址", 1)))
                .andExpect(jsonPath("$.code").value(403));
        mockMvc.perform(delete("/api/user/address/" + mine).header("Authorization", "Bearer " + otherToken))
                .andExpect(jsonPath("$.code").value(403));
        mockMvc.perform(post("/api/user/address/" + mine + "/default")
                        .header("Authorization", "Bearer " + otherToken))
                .andExpect(jsonPath("$.code").value(403));

        // 原数据没被改动
        JsonNode list = list();
        assertEquals(1, list.size());
        assertEquals("张三", list.get(0).get("consignee").asText());
    }

    private long create(String consignee, String phone, String detail, int isDefault) throws Exception {
        MvcResult result = mockMvc.perform(auth(post("/api/user/address"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(consignee, phone, detail, isDefault)))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .get("data").get("id").asLong();
    }

    private String body(String consignee, String phone, String detail, int isDefault) {
        return "{\"consignee\":\"" + consignee + "\",\"phone\":\"" + phone + "\","
                + "\"province\":\"广东省\",\"city\":\"深圳市\",\"district\":\"南山区\","
                + "\"detail\":\"" + detail + "\",\"label\":\"公司\",\"isDefault\":" + isDefault + "}";
    }

    private JsonNode list() throws Exception {
        MvcResult result = mockMvc.perform(auth(get("/api/user/address/list")))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("data");
    }

    private long defaultId() throws Exception {
        for (JsonNode item : list()) {
            if (item.get("isDefault").asInt() == 1) {
                return item.get("id").asLong();
            }
        }
        return -1;
    }

    private int countDefaults() throws Exception {
        int count = 0;
        for (JsonNode item : list()) {
            if (item.get("isDefault").asInt() == 1) {
                count++;
            }
        }
        return count;
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder builder) {
        return builder.header("Authorization", "Bearer " + token);
    }
}
