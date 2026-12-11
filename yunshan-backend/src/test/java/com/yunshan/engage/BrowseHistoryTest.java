package com.yunshan.engage;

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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * 浏览历史（W12）。
 *
 * <p>核心验证点是「<b>同一目标只留一条，且时间会刷新</b>」。
 * 这条一旦写错，症状是「最近浏览被同一个菜占满」（只插不刷新）
 * 或者「浏览顺序不对，刚看的排在后面」（catch 冲突后忘了 update）。
 * 所以断言不能只看「有几条」，必须看<b>记录的 id 没变、view_time 变了</b>。
 */
@SpringBootTest
@AutoConfigureMockMvc
@com.yunshan.testsupport.CleanExtensionTables
class BrowseHistoryTest {

    private static final String USER_LOGIN = "{\"phone\":\"13800138000\",\"code\":\"1234\"}";
    private static final long DISH_ID = 3L;      // 水煮肉片
    private static final long DISH_ID_2 = 4L;    // 鱼香肉丝
    private static final long SETMEAL_ID = 2L;   // 双人套餐

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("记录浏览：列表里出现目标名/图/价与浏览时间")
    void recordShouldAppearInList() throws Exception {
        String token = loginUser();
        clearAll(token);

        mockMvc.perform(auth(post("/api/user/history/record"), token)
                        .contentType(MediaType.APPLICATION_JSON).content(browseJson(1, DISH_ID)))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").value(true));

        mockMvc.perform(auth(get("/api/user/history/list"), token))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].targetType").value(1))
                .andExpect(jsonPath("$.data[0].targetId").value((int) DISH_ID))
                .andExpect(jsonPath("$.data[0].name").value("水煮肉片"))
                .andExpect(jsonPath("$.data[0].image").value("/images/dish/shuizhu.jpg"))
                .andExpect(jsonPath("$.data[0].price").value(38.00))
                // viewTime 不能为空：前端显示「3 分钟前浏览」全靠它
                .andExpect(jsonPath("$.data[0].viewTime").exists());
    }

    @Test
    @DisplayName("同目标只留一条：重复浏览 id 不变、view_time 变新、条数仍是 1")
    void repeatBrowseShouldKeepSingleRowAndRefreshTime() throws Exception {
        String token = loginUser();
        clearAll(token);

        mockMvc.perform(auth(post("/api/user/history/record"), token)
                        .contentType(MediaType.APPLICATION_JSON).content(browseJson(1, DISH_ID)))
                .andExpect(jsonPath("$.code").value(200));

        MvcResult first = mockMvc.perform(auth(get("/api/user/history/list"), token)).andReturn();
        JsonNode firstRow = readData(first).get(0);
        long firstId = firstRow.get("id").asLong();
        String firstTime = firstRow.get("viewTime").asText();

        // 等一秒，让 view_time 能被区分开（表是秒精度 datetime，同秒内刷不新是库的物理限制）
        Thread.sleep(1100);

        mockMvc.perform(auth(post("/api/user/history/record"), token)
                        .contentType(MediaType.APPLICATION_JSON).content(browseJson(1, DISH_ID)))
                .andExpect(jsonPath("$.code").value(200));

        MvcResult second = mockMvc.perform(auth(get("/api/user/history/list"), token))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andReturn();
        JsonNode secondRow = readData(second).get(0);

        assertEquals(firstId, secondRow.get("id").asLong(), "重复浏览必须复用同一行，不能插新记录");
        assertNotEquals(firstTime, secondRow.get("viewTime").asText(),
                "重复浏览必须把 view_time 刷新到更晚的时间");
    }

    @Test
    @DisplayName("不同目标各留一条，按浏览时间倒序（最后看的排第一）")
    void multipleTargetsOrderedByViewTimeDesc() throws Exception {
        String token = loginUser();
        clearAll(token);

        mockMvc.perform(auth(post("/api/user/history/record"), token)
                .contentType(MediaType.APPLICATION_JSON).content(browseJson(1, DISH_ID)));
        Thread.sleep(1100);
        mockMvc.perform(auth(post("/api/user/history/record"), token)
                .contentType(MediaType.APPLICATION_JSON).content(browseJson(2, SETMEAL_ID)));

        mockMvc.perform(auth(get("/api/user/history/list"), token))
                .andExpect(jsonPath("$.data.length()").value(2))
                // 最新浏览的套餐排第一
                .andExpect(jsonPath("$.data[0].targetType").value(2))
                .andExpect(jsonPath("$.data[0].targetId").value((int) SETMEAL_ID))
                .andExpect(jsonPath("$.data[0].name").value("双人套餐"))
                .andExpect(jsonPath("$.data[1].targetType").value(1))
                .andExpect(jsonPath("$.data[1].targetId").value((int) DISH_ID));
    }

    @Test
    @DisplayName("清空：返回删除条数，清完列表为空（副作用验证）")
    void clearShouldRemoveAll() throws Exception {
        String token = loginUser();
        clearAll(token);

        mockMvc.perform(auth(post("/api/user/history/record"), token)
                .contentType(MediaType.APPLICATION_JSON).content(browseJson(1, DISH_ID)));
        mockMvc.perform(auth(post("/api/user/history/record"), token)
                .contentType(MediaType.APPLICATION_JSON).content(browseJson(1, DISH_ID_2)));

        mockMvc.perform(auth(get("/api/user/history/list"), token))
                .andExpect(jsonPath("$.data.length()").value(2));

        mockMvc.perform(auth(post("/api/user/history/clear"), token))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").value(2))
                .andExpect(jsonPath("$.msg").value("已清空浏览历史"));

        mockMvc.perform(auth(get("/api/user/history/list"), token))
                .andExpect(jsonPath("$.data.length()").value(0));

        // 再清一次：没东西可清，返回 0 但仍是 200
        mockMvc.perform(auth(post("/api/user/history/clear"), token))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").value(0));
    }

    @Test
    @DisplayName("limit 生效且被上限截断：传 1 只返回 1 条")
    void limitShouldBeHonored() throws Exception {
        String token = loginUser();
        clearAll(token);

        mockMvc.perform(auth(post("/api/user/history/record"), token)
                .contentType(MediaType.APPLICATION_JSON).content(browseJson(1, DISH_ID)));
        mockMvc.perform(auth(post("/api/user/history/record"), token)
                .contentType(MediaType.APPLICATION_JSON).content(browseJson(1, DISH_ID_2)));

        mockMvc.perform(auth(get("/api/user/history/list?limit=1"), token))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.length()").value(1));
    }

    // ---------------------------------------------------------------

    private String loginUser() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/user/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content(USER_LOGIN))
                .andExpect(jsonPath("$.code").value(200)).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.token");
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder builder, String token) {
        return builder.header("Authorization", "Bearer " + token);
    }

    private String browseJson(int type, long id) {
        return "{\"targetType\":" + type + ",\"targetId\":" + id + "}";
    }

    private JsonNode readData(MvcResult result) throws Exception {
        String body = result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        return objectMapper.readTree(body).get("data");
    }

    /** 清空该用户的浏览历史，保证用例互不影响。 */
    private void clearAll(String token) throws Exception {
        mockMvc.perform(auth(post("/api/user/history/clear"), token));
        MvcResult list = mockMvc.perform(auth(get("/api/user/history/list"), token)).andReturn();
        assertTrue(readData(list).size() == 0, "前置清理失败：浏览历史没清干净");
    }
}
