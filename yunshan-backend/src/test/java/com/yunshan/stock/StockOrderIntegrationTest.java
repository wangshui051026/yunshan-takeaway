package com.yunshan.stock;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import com.yunshan.testsupport.CleanExtensionTables;

/**
 * 库存与订单接线测试（W14）。
 *
 * <p><b>为什么必须单独有这个类</b>：W12 把库存模块写完、测试也写了，
 * 但 {@code DishStockService.deductForOrder} 从来没被订单流程调用过 ——
 * 商家设「今天只有 2 份」，顾客照样能下 10 单。
 * 模块自测全绿不等于功能可用，**接线本身要有测试**。
 *
 * <p>这个类只验一件事：下单真的扣了库存、取消真的还了库存。
 * 库存模块自身的规则（限量/沽清/低库存）由 {@code DishStockTest} 负责。
 */
@SpringBootTest
@AutoConfigureMockMvc
@CleanExtensionTables
class StockOrderIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbc;

    private String userToken;
    private String shopToken;
    private long seq;

    @BeforeEach
    void setUp() throws Exception {
        userToken = login("/api/user/auth/login", "{\"phone\":\"13800138000\",\"code\":\"1234\"}");
        shopToken = login("/api/shop/auth/login", "{\"username\":\"shop01\",\"password\":\"123456\"}");
        seq = System.nanoTime();
    }

    private String login(String url, String body) throws Exception {
        MvcResult r = mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return JsonPath.read(r.getResponse().getContentAsString(), "$.data.token");
    }

    /** 给某个菜设今天的库存总量。 */
    private void setStock(long dishId, int total) throws Exception {
        mockMvc.perform(post("/api/shop/stock/set")
                        .header("Authorization", "Bearer " + shopToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dishId\":" + dishId + ",\"totalStock\":" + total + "}"))
                .andExpect(jsonPath("$.code").value(200));
    }

    /** 读某个菜今天的已售数。 */
    private int soldCount(long dishId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT sold_count FROM dish_stock WHERE dish_id = ? AND stock_date = CURDATE()", dishId);
        if (rows.isEmpty()) {
            return 0;
        }
        return ((Number) rows.get(0).get("sold_count")).intValue();
    }

    /** 下一单，返回响应 body（可能失败，不抛断言）。 */
    private String submitOrder(long dishId, int number) throws Exception {
        String key = "stock-it-" + seq + "-" + (++seq);
        return mockMvc.perform(post("/api/user/order/submit")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[{\"dishId\":" + dishId + ",\"number\":" + number
                                + "}],\"idempotencyKey\":\"" + key + "\"}"))
                .andReturn().getResponse().getContentAsString();
    }

    private int bizCode(String json) {
        return json == null || json.isEmpty() ? -1
                : ((Number) JsonPath.read(json, "$.code")).intValue();
    }

    // ------------------------------------------------------------------

    @Test
    @DisplayName("下单真的扣库存：设 10 份、下 3 份，已售变成 3")
    void submitShouldDeductStock() throws Exception {
        setStock(1, 10);
        int before = soldCount(1);

        String body = submitOrder(1, 3);
        assertEquals(200, bizCode(body), "库存够，下单应当成功：" + body);

        assertEquals(before + 3, soldCount(1),
                "下单 3 份后已售数应增加 3（这是 W12 漏掉的接线）");
    }

    @Test
    @DisplayName("库存不够时下单被拒，且已售数不变（事务回滚）")
    void submitShouldRejectWhenShortage() throws Exception {
        setStock(1, 2);
        int before = soldCount(1);

        String body = submitOrder(1, 5);
        assertEquals(600, bizCode(body), "库存只有 2 份却买 5 份，必须被业务拒绝：" + body);
        assertTrue(body.contains("仅剩") || body.contains("库存") || body.contains("沽清"),
                "提示要说清是库存问题，实际：" + body);

        assertEquals(before, soldCount(1), "下单失败不能留下扣减痕迹（整单回滚）");
    }

    @Test
    @DisplayName("沽清的菜不能下单")
    void soldoutDishCannotBeOrdered() throws Exception {
        setStock(1, 10);
        // 沽清
        mockMvc.perform(post("/api/shop/stock/soldout")
                        .header("Authorization", "Bearer " + shopToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dishId\":1,\"reason\":\"接线测试沽清\"}"))
                .andExpect(jsonPath("$.code").value(200));

        String body = submitOrder(1, 1);
        assertEquals(600, bizCode(body), "沽清的菜必须下不了单：" + body);
    }

    @Test
    @DisplayName("取消订单会把库存还回去")
    void cancelShouldRestoreStock() throws Exception {
        setStock(1, 10);
        int before = soldCount(1);

        String body = submitOrder(1, 3);
        assertEquals(200, bizCode(body));
        long orderId = ((Number) JsonPath.read(body, "$.data.orderId")).longValue();
        assertEquals(before + 3, soldCount(1), "下单后已售 +3");

        // 取消
        mockMvc.perform(post("/api/user/order/" + orderId + "/cancel")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(jsonPath("$.code").value(200));

        assertEquals(before, soldCount(1),
                "取消后库存必须还回去，否则这些份数就永久消失了");
    }

    @Test
    @DisplayName("不限量的菜（total=0）：下单不设上限，但已售数照样累加")
    void unlimitedDishStillTracksSold() throws Exception {
        setStock(1, 0);   // 0 = 不限量
        int before = soldCount(1);

        String body = submitOrder(1, 2);
        assertEquals(200, bizCode(body), "不限量的菜应当随便买：" + body);
        assertEquals(before + 2, soldCount(1),
                "不限量也要记已售数——商家中途改成限量时，这就是正确的起点");
    }

    @Test
    @DisplayName("同一道菜分两行下单：合并后判断，不会各自通过而合计超量")
    void sameDishMultipleLinesShouldMerge() throws Exception {
        setStock(1, 5);
        int before = soldCount(1);

        // 两行各 3 份，合计 6 > 5，必须被拒
        String key = "stock-it-merge-" + seq + "-" + (++seq);
        String body = mockMvc.perform(post("/api/user/order/submit")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[{\"dishId\":1,\"number\":3},{\"dishId\":1,\"number\":3}],"
                                + "\"idempotencyKey\":\"" + key + "\"}"))
                .andReturn().getResponse().getContentAsString();

        assertEquals(600, bizCode(body),
                "同一道菜两行各 3 份、库存 5 份，合计超量必须被拒（各自判会误放行）：" + body);
        assertEquals(before, soldCount(1), "失败后已售数不变");
    }
}
