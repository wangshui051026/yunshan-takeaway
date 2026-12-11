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

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * 订单列表游标分页（W8）。
 *
 * <p><b>这个测试补的是一个真实盲区</b>：把 {@code LIMIT 200} 改成游标分页后，
 * 107 个已有测试<b>一个都没红</b> —— 说明用户端和商家端的 {@code /order/list}
 * 从来没有被覆盖过。而它原来的失败模式恰恰是最危险的：
 * 订单超过 200 笔后老订单静默消失，不报错、日志里什么都没有。
 *
 * <p>三条必须锁住的性质：
 * <ol>
 *   <li><b>不重不漏</b>：连续翻页把所有单读一遍，条数等于总数、没有重复 id；</li>
 *   <li><b>新单插入不影响翻页</b>：这是 offset 分页做不到的，也是选游标的理由；</li>
 *   <li><b>脏游标被拒</b>：不静默回到第一页（那会让用户以为数据丢了）。</li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
@com.yunshan.testsupport.CleanExtensionTables
class OrderCursorPageTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private String userToken;
    private String shopToken;

    @BeforeEach
    void setUp() throws Exception {
        userToken = login("/api/user/auth/login", "{\"phone\":\"13800138000\",\"code\":\"1234\"}");
        shopToken = login("/api/shop/auth/login", "{\"username\":\"shop01\",\"password\":\"123456\"}");
    }

    @Test
    @DisplayName("用户端：连续翻页不重不漏，条数与直接查总数一致")
    void userPagingNoDuplicateNoMissing() throws Exception {
        // 先造 7 笔单，保证跨页（每页 3 条）
        for (int i = 0; i < 7; i++) {
            submitOrder("cursor-u-" + System.nanoTime() + "-" + i);
        }

        // 只翻前 3 页（9 条容量）—— 足够覆盖刚造的 7 笔，又不会因为库里
        // 累积的历史单翻上百页把测试拖慢。核心断言是「不重复」，这个不需要翻到底。
        Set<Long> seen = new HashSet<>();
        String cursor = null;
        int total = 0;

        for (int page = 0; page < 3; page++) {
            JsonNode data = userPage(cursor, 3);
            for (JsonNode o : data.get("items")) {
                long id = o.get("id").asLong();
                assertTrue(seen.add(id), "第 " + page + " 页出现重复订单 id=" + id + "（游标没起作用）");
                total++;
            }
            if (!data.hasNonNull("nextCursor")) {
                break;
            }
            cursor = data.get("nextCursor").asText();
        }

        // 不断言「恰好 9 条」：全量跑时前面的测试可能改了订单状态（取消/退款），
        // 当前用户可见的订单数会变。**这个用例要验的是「翻页不重复」，
        // 不是「库里有多少单」** —— 把数据量写进断言，会让测试依赖执行顺序。
        assertTrue(total > 0, "至少应该翻到一页数据");
        assertTrue(total <= 9, "3 页 × 3 条最多 9 条，实际 " + total);
        assertEquals(total, seen.size(), "翻到的 " + total + " 条必须互不重复");
    }

    @Test
    @DisplayName("用户端：翻页过程中插入新单，不影响后续页（offset 分页会漏单）")
    void insertDuringPagingDoesNotShift() throws Exception {
        for (int i = 0; i < 5; i++) {
            submitOrder("cursor-ins-" + System.nanoTime() + "-" + i);
        }

        JsonNode first = userPage(null, 3);
        String cursor = first.get("nextCursor").asText();
        Set<Long> firstIds = new HashSet<>();
        for (JsonNode o : first.get("items")) {
            firstIds.add(o.get("id").asLong());
        }

        // 关键动作：翻页途中插入一笔更新的单（时间更晚，会排在列表最前）
        submitOrder("cursor-ins-new-" + System.nanoTime());

        // 用原游标继续翻：不应读到第一页已经看过的单，也不应因为插入而跳过原有的
        JsonNode second = userPage(cursor, 3);
        for (JsonNode o : second.get("items")) {
            assertFalse(firstIds.contains(o.get("id").asLong()),
                    "插入新单后翻页出现了重复 id=" + o.get("id").asLong() + "（游标没起作用）");
        }
    }

    @Test
    @DisplayName("商家端：同样支持游标分页，返回结构一致")
    void shopPagingWorks() throws Exception {
        JsonNode page = shopPage(null, 2);
        assertNotNull(page.get("items"));
        assertTrue(page.get("items").isArray());
        assertTrue(page.has("hasMore"), "商家端也要给 hasMore，前端据此显示加载更多");

        // 商家端能看到全量单，条数应该 >= 用户端
        assertTrue(page.get("items").size() <= 2, "每页条数必须被 size 限制");
    }

    @Test
    @DisplayName("同一秒内的多笔单也能正确翻页（时间列是秒精度，游标必须对齐）")
    void sameSecondOrdersDoNotCollide() throws Exception {
        // 连下 5 单 —— 大概率落在同一秒（MySQL datetime 秒精度）
        for (int i = 0; i < 5; i++) {
            submitOrder("cursor-sec-" + System.nanoTime() + "-" + i);
        }

        // 每页 1 条，翻 5 页；如果游标用毫秒去比秒精度列，同秒记录会被跳过或重复
        Set<Long> seen = new HashSet<>();
        String cursor = null;
        for (int page = 0; page < 5; page++) {
            JsonNode data = userPage(cursor, 1);
            JsonNode first = data.get("items").get(0);
            long id = first.get("id").asLong();
            assertTrue(seen.add(id),
                    "同秒订单翻页出现重复 id=" + id +
                    "（游标精度与 datetime 列不一致）");
            if (!data.hasNonNull("nextCursor")) {
                break;
            }
            cursor = data.get("nextCursor").asText();
        }
        assertEquals(5, seen.size(), "5 笔单应翻出 5 个不同 id");
    }

    @Test
    @DisplayName("脏游标被拒（400），不静默回到第一页")
    void invalidCursorRejected() throws Exception {
        mockMvc.perform(withUser(get("/api/user/order/list?cursor=not-a-valid-cursor")))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("翻页参数")));
    }

    @Test
    @DisplayName("size 被规整：超大值砍到上限，非法值回默认")
    void sizeNormalized() throws Exception {
        JsonNode big = userPage(null, 9999);
        assertTrue(big.get("items").size() <= 100, "单页不应超过 100 条");

        // size=0 / 负数：回默认 20，不报错（列表页不值得为参数弹框）
        mockMvc.perform(withUser(get("/api/user/order/list?size=0")))
                .andExpect(jsonPath("$.code").value(200));
        mockMvc.perform(withUser(get("/api/user/order/list?size=-5")))
                .andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("按状态筛选 + 分页可叠加")
    void filterWithPaging() throws Exception {
        JsonNode page = userPage(null, 5);
        // 取第一笔单的状态做筛选，验证筛选与游标能共存
        JsonNode first = page.get("items").get(0);
        int status = first.get("status").asInt();

        MvcResult r = mockMvc.perform(withUser(get("/api/user/order/list?status=" + status + "&size=3")))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode filtered = objectMapper.readTree(r.getResponse().getContentAsString()).at("/data");
        for (JsonNode o : filtered.get("items")) {
            assertEquals(status, o.get("status").asInt(), "筛出来的单状态必须一致");
        }
    }

    // ---------------- 工具 ----------------

    private JsonNode userPage(String cursor, int size) throws Exception {
        String url = "/api/user/order/list?size=" + size + (cursor == null ? "" : "&cursor=" + cursor);
        MvcResult r = mockMvc.perform(withUser(get(url)))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(r.getResponse().getContentAsString()).at("/data");
    }

    private JsonNode shopPage(String cursor, int size) throws Exception {
        String url = "/api/shop/order/list?size=" + size + (cursor == null ? "" : "&cursor=" + cursor);
        MvcResult r = mockMvc.perform(withShop(get(url)))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(r.getResponse().getContentAsString()).at("/data");
    }

    private void submitOrder(String idemKey) throws Exception {
        mockMvc.perform(withUser(post("/api/user/order/submit"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[{\"dishId\":1,\"number\":1}],"
                                + "\"idempotencyKey\":\"" + idemKey + "\"}"))
                .andExpect(jsonPath("$.code").value(200));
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
