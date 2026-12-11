package com.yunshan.engage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import com.yunshan.engage.dto.FavoriteDTO;
import com.yunshan.engage.service.FavoriteService;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * 收藏（W12 收藏模块）。
 *
 * <p>重点验两件事：
 * <ol>
 *   <li><b>幂等</b>：重复收藏不报错也不重复插（靠 {@code uk_fav} 唯一索引）；</li>
 *   <li><b>列表带在售状态</b>：下架的目标仍出现在收藏里，只是 {@code onSale=false}。</li>
 * </ol>
 *
 * <p>下架用例会临时把菜品 status 改成 0，跑完在 finally 里改回来 ——
 * 不改回来会污染后续用例（菜单少了菜，订单测试就找不到 id）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@com.yunshan.testsupport.CleanExtensionTables
class FavoriteTest {

    private static final String USER_LOGIN = "{\"phone\":\"13800138000\",\"code\":\"1234\"}";
    private static final long DISH_ID = 2L;      // 麻婆豆腐，18.00
    private static final long SETMEAL_ID = 1L;   // 单人工作餐，32.00

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private FavoriteService favoriteService;

    @Autowired
    private com.yunshan.shop.mapper.DishMapper dishMapper;

    @Test
    @DisplayName("收藏成功：列表里出现目标名/图/价/在售状态，check 接口同步为 true")
    void addShouldAppearInList() throws Exception {
        String token = loginUser();
        clearAll(token);

        mockMvc.perform(auth(post("/api/user/favorite/add"), token)
                        .contentType(MediaType.APPLICATION_JSON).content(favJson(1, DISH_ID)))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").value(true))
                .andExpect(jsonPath("$.msg").value("已收藏"));

        MvcResult listResult = mockMvc.perform(auth(get("/api/user/favorite/list"), token))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].targetType").value(1))
                .andExpect(jsonPath("$.data[0].targetId").value((int) DISH_ID))
                // join 出来的字段是收藏模块存在的意义：光存 id 前端没法展示
                .andExpect(jsonPath("$.data[0].name").value("麻婆豆腐"))
                .andExpect(jsonPath("$.data[0].image").value("/images/dish/mapo.jpg"))
                .andExpect(jsonPath("$.data[0].price").value(18.00))
                .andExpect(jsonPath("$.data[0].onSale").value(true))
                .andReturn();
        assertTrue(readData(listResult).size() == 1, "列表应有且只有一条");

        mockMvc.perform(auth(get("/api/user/favorite/check?targetType=1&targetId=" + DISH_ID), token))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.favorited").value(true));
    }

    @Test
    @DisplayName("重复收藏幂等：第二次返回 200 但 data=false，列表仍只有一条")
    void duplicateAddShouldBeIdempotent() throws Exception {
        String token = loginUser();
        clearAll(token);

        mockMvc.perform(auth(post("/api/user/favorite/add"), token)
                        .contentType(MediaType.APPLICATION_JSON).content(favJson(1, DISH_ID)))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").value(true));

        // 第二次：不报错，但明确告诉调用方「本来就是收藏状态」——靠唯一索引而不是先查后插
        mockMvc.perform(auth(post("/api/user/favorite/add"), token)
                        .contentType(MediaType.APPLICATION_JSON).content(favJson(1, DISH_ID)))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").value(false))
                .andExpect(jsonPath("$.msg").value("已经在收藏夹里了"));

        // 副作用：没有插出第二行
        MvcResult listResult = mockMvc.perform(auth(get("/api/user/favorite/list"), token))
                .andExpect(jsonPath("$.code").value(200)).andReturn();
        assertEquals(1, readData(listResult).size(), "重复收藏不应产生第二条记录");

        // Service 层也再验一次（Controller 的布尔返回值不等于 DB 状态）
        Long userId = currentUserId(token);
        assertTrue(favoriteService.isFavorited(userId, 1, DISH_ID));
    }

    @Test
    @DisplayName("取消收藏：列表变空；重复取消仍 200（目标状态已达成）")
    void removeShouldWork() throws Exception {
        String token = loginUser();
        clearAll(token);

        mockMvc.perform(auth(post("/api/user/favorite/add"), token)
                        .contentType(MediaType.APPLICATION_JSON).content(favJson(2, SETMEAL_ID)))
                .andExpect(jsonPath("$.data").value(true));

        mockMvc.perform(auth(post("/api/user/favorite/remove"), token)
                        .contentType(MediaType.APPLICATION_JSON).content(favJson(2, SETMEAL_ID)))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").value(true))
                .andExpect(jsonPath("$.msg").value("已取消收藏"));

        mockMvc.perform(auth(get("/api/user/favorite/list"), token))
                .andExpect(jsonPath("$.data.length()").value(0));

        // 再取消一次：幂等，仍 200
        mockMvc.perform(auth(post("/api/user/favorite/remove"), token)
                        .contentType(MediaType.APPLICATION_JSON).content(favJson(2, SETMEAL_ID)))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").value(false))
                .andExpect(jsonPath("$.msg").value("本来就没有收藏"));
    }

    @Test
    @DisplayName("列表带在售状态：菜品下架后 onSale=false 但仍然留在收藏里")
    void listShouldReflectOffSaleStatus() throws Exception {
        String token = loginUser();
        clearAll(token);

        mockMvc.perform(auth(post("/api/user/favorite/add"), token)
                        .contentType(MediaType.APPLICATION_JSON).content(favJson(1, DISH_ID)))
                .andExpect(jsonPath("$.data").value(true));

        com.yunshan.shop.entity.Dish dish = dishMapper.selectById(DISH_ID);
        Integer originalStatus = dish.getStatus();
        try {
            dish.setStatus(0);          // 模拟商家下架
            dishMapper.updateById(dish);

            MvcResult result = mockMvc.perform(auth(get("/api/user/favorite/list"), token))
                    .andExpect(jsonPath("$.code").value(200))
                    // 关键：下架不从列表消失，否则顾客以为收藏丢了
                    .andExpect(jsonPath("$.data.length()").value(1))
                    .andExpect(jsonPath("$.data[0].name").value("麻婆豆腐"))
                    .andExpect(jsonPath("$.data[0].onSale").value(false))
                    .andReturn();
            assertEquals(1, readData(result).size());
        } finally {
            dish.setStatus(originalStatus);   // 必须复原，否则污染菜单相关的其他用例
            dishMapper.updateById(dish);
        }
    }

    @Test
    @DisplayName("切换收藏：true/false 交替，返回最终状态")
    void toggleShouldFlipState() throws Exception {
        String token = loginUser();
        clearAll(token);

        mockMvc.perform(auth(post("/api/user/favorite/toggle"), token)
                        .contentType(MediaType.APPLICATION_JSON).content(favJson(1, DISH_ID)))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").value(true));

        mockMvc.perform(auth(post("/api/user/favorite/toggle"), token)
                        .contentType(MediaType.APPLICATION_JSON).content(favJson(1, DISH_ID)))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").value(false));

        assertFalse(favoriteService.isFavorited(currentUserId(token), 1, DISH_ID));
    }

    @Test
    @DisplayName("目标类型非 1/2 被拒：DTO 校验返回 400")
    void invalidTargetTypeShouldBeRejected() throws Exception {
        String token = loginUser();
        mockMvc.perform(auth(post("/api/user/favorite/add"), token)
                        .contentType(MediaType.APPLICATION_JSON).content(favJson(3, DISH_ID)))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("只能是 1")));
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

    private String favJson(int type, long id) {
        return "{\"targetType\":" + type + ",\"targetId\":" + id + "}";
    }

    private JsonNode readData(MvcResult result) throws Exception {
        String body = result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        return objectMapper.readTree(body).get("data");
    }

    /** 用手机号反查 userId，方便直接调 Service 断言。 */
    private Long currentUserId(String token) {
        return applicationContext.getBean(com.yunshan.user.mapper.UserMapper.class)
                .selectList(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper
                        <com.yunshan.user.entity.User>()
                        .eq(com.yunshan.user.entity.User::getPhone, "13800138000"))
                .get(0).getId();
    }

    @Autowired
    private org.springframework.context.ApplicationContext applicationContext;

    /** 清空该用户全部收藏，保证用例之间互不影响（同一账号 13800138000 被多处使用）。 */
    private void clearAll(String token) throws Exception {
        MvcResult listResult = mockMvc.perform(auth(get("/api/user/favorite/list"), token)).andReturn();
        JsonNode data = readData(listResult);
        for (JsonNode node : data) {
            String body = "{\"targetType\":" + node.get("targetType").asInt()
                    + ",\"targetId\":" + node.get("targetId").asLong() + "}";
            mockMvc.perform(auth(post("/api/user/favorite/remove"), token)
                    .contentType(MediaType.APPLICATION_JSON).content(body));
        }
    }

    /** 让 DTO 的校验注解有编译期依赖，避免 IDE 报「未使用」。 */
    @SuppressWarnings("unused")
    private FavoriteDTO unused() {
        return new FavoriteDTO();
    }
}
