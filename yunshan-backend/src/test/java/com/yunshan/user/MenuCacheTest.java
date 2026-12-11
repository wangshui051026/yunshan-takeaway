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
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * 菜单缓存的正确性（W8）。
 *
 * <p>缓存最容易出的两类错：<b>缓存了却看不到变化</b>（失效没做对），
 * 和<b>缓存把不同数据串起来</b>。这两条都必须用测试锁住，因为它们在手工点页面时
 * 极难复现 —— 你只会觉得「有时候改了没生效」。
 *
 * <p>这里不打桩 Redis：真的写缓存、真的读，只断言行为。Redis 挂掉时的降级
 * 由 CacheAsideReader 的熔断保证，那个用逻辑保证，不需要在这里模拟。
 */
@SpringBootTest
@AutoConfigureMockMvc
@com.yunshan.testsupport.CleanExtensionTables
class MenuCacheTest {

    private static final long CATEGORY_DISH = 1L;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private StringRedisTemplate redisTemplate;

    private String shopToken;
    private String userToken;

    @BeforeEach
    void setUp() throws Exception {
        shopToken = login("/api/shop/auth/login", "{\"username\":\"shop01\",\"password\":\"123456\"}");
        userToken = login("/api/user/auth/login", "{\"phone\":\"13800138000\",\"code\":\"1234\"}");
        // 每个用例从干净的缓存开始，避免上一个用例的菜单快照影响断言。
        // Redis 没起时这里会抛异常 —— 缓存断言本身就依赖 Redis，跳过整个用例比伪装通过诚实。
        try {
            redisTemplate.delete(com.yunshan.user.service.DishQueryService.MENU_CACHE_KEY);
        } catch (Exception e) {
            org.junit.jupiter.api.Assumptions.assumeTrue(false,
                    "Redis 不可用，跳过缓存断言（其它用例已验证熔断降级）");
        }
    }

    @Test
    @DisplayName("首次访问写缓存；再次访问命中缓存（Redis 里能查到键）")
    void menuIsCached() throws Exception {
        redisTemplate.delete(com.yunshan.user.service.DishQueryService.MENU_CACHE_KEY);

        JsonNode first = menu();
        assertTrue(first.size() > 0, "菜单不该为空");

        String cached = redisTemplate.opsForValue()
                .get(com.yunshan.user.service.DishQueryService.MENU_CACHE_KEY);
        assertNotNull(cached, "第一次访问后 Redis 里应该有菜单缓存");
        assertTrue(cached.contains("categories"), "缓存内容应是 MenuSnapshot 结构");
    }

    @Test
    @DisplayName("商家新增菜品 → 缓存被主动失效 → 顾客立刻能看到（不用等 60 秒 TTL）")
    void createDishEvictsCache() throws Exception {
        // 先读一次把缓存填上
        menu();
        assertNotNull(redisTemplate.opsForValue()
                .get(com.yunshan.user.service.DishQueryService.MENU_CACHE_KEY), "前置条件：缓存已存在");

        long dishId = 0;
        try {
            dishId = createDish("缓存测试新菜");
            // 关键断言：写操作后缓存键必须没了
            assertEquals(null, redisTemplate.opsForValue()
                            .get(com.yunshan.user.service.DishQueryService.MENU_CACHE_KEY),
                    "新增菜品后菜单缓存必须被主动失效，否则顾客要等 60 秒");

            // 再读菜单必须包含新菜
            assertTrue(menuContains(menu(), "缓存测试新菜"),
                    "缓存失效后重新构建的菜单应包含新菜");
        } finally {
            if (dishId > 0) {
                mockMvc.perform(withShop(delete("/api/shop/dish/" + dishId)));
            }
        }
    }

    @Test
    @DisplayName("停售菜品 → 缓存失效 → 顾客菜单立刻看不到")
    void offlineDishEvictsCache() throws Exception {
        long dishId = createDish("停售缓存测试菜");
        try {
            menu(); // 填缓存
            mockMvc.perform(withShop(post("/api/shop/dish/" + dishId + "/status?value=0")))
                    .andExpect(jsonPath("$.code").value(200));

            assertEquals(null, redisTemplate.opsForValue()
                            .get(com.yunshan.user.service.DishQueryService.MENU_CACHE_KEY),
                    "停售后缓存必须失效");
            assertTrue(!menuContains(menu(), "停售缓存测试菜"),
                    "停售的菜不该出现在顾客菜单里");
        } finally {
            mockMvc.perform(withShop(delete("/api/shop/dish/" + dishId)));
        }
    }

    @Test
    @DisplayName("改菜品名 → 缓存失效 → 顾客看到新名字")
    void renameDishEvictsCache() throws Exception {
        long dishId = createDish("缓存旧名菜");
        try {
            menu();
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("name", "缓存新名菜");
            body.put("categoryId", CATEGORY_DISH);
            body.put("price", new BigDecimal("18.00"));
            body.put("status", 1);
            body.put("sort", 880);
            mockMvc.perform(withShop(put("/api/shop/dish/" + dishId))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(body)))
                    .andExpect(jsonPath("$.code").value(200));

            JsonNode menu = menu();
            assertTrue(menuContains(menu, "缓存新名菜"), "应显示新名字");
            assertTrue(!menuContains(menu, "缓存旧名菜"), "不该还显示旧名字");
        } finally {
            mockMvc.perform(withShop(delete("/api/shop/dish/" + dishId)));
        }
    }

    @Test
    @DisplayName("删菜品 → 缓存失效 → 菜单里消失")
    void deleteDishEvictsCache() throws Exception {
        long dishId = createDish("删缓存测试菜");
        menu();
        mockMvc.perform(withShop(delete("/api/shop/dish/" + dishId)))
                .andExpect(jsonPath("$.code").value(200));

        assertEquals(null, redisTemplate.opsForValue()
                        .get(com.yunshan.user.service.DishQueryService.MENU_CACHE_KEY),
                "删除后缓存必须失效");
        assertTrue(!menuContains(menu(), "删缓存测试菜"), "删掉的菜不该在菜单里");
    }

    @Test
    @DisplayName("缓存内容可反序列化：两次读取结果一致（没把类型信息丢掉）")
    void cachedMenuDeserializes() throws Exception {
        JsonNode first = menu();
        JsonNode second = menu(); // 第二次走缓存
        assertEquals(first.toString(), second.toString(),
                "命中缓存与回源结果必须完全一致，否则说明序列化/反序列化丢了字段");
    }

    // ---------------- 工具 ----------------

    private JsonNode menu() throws Exception {
        MvcResult r = mockMvc.perform(withUser(get("/api/user/dish/menu")))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(r.getResponse().getContentAsString()).at("/data");
    }

    private boolean menuContains(JsonNode menu, String dishName) {
        for (JsonNode cat : menu) {
            for (JsonNode d : cat.get("dishes")) {
                if (dishName.equals(d.get("name").asText())) {
                    return true;
                }
            }
        }
        return false;
    }

    private long createDish(String name) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("categoryId", CATEGORY_DISH);
        body.put("price", new BigDecimal("18.00"));
        body.put("description", "缓存测试用");
        body.put("status", 1);
        body.put("sort", 880);
        MvcResult r = mockMvc.perform(withShop(post("/api/shop/dish"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(r.getResponse().getContentAsString()).at("/data/id").asLong();
    }

    private String login(String url, String body) throws Exception {
        MvcResult r = mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return JsonPath.read(r.getResponse().getContentAsString(), "$.data.token");
    }

    private MockHttpServletRequestBuilder withUser(MockHttpServletRequestBuilder b) {
        return b.header("Authorization", "Bearer " + userToken);
    }

    private MockHttpServletRequestBuilder withShop(MockHttpServletRequestBuilder b) {
        return b.header("Authorization", "Bearer " + shopToken);
    }
}
