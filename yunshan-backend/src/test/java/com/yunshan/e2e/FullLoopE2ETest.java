package com.yunshan.e2e;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import com.yunshan.common.constant.OrderStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 端到端闭环冒烟（W1 出口）：登录 → 看菜单 → 加购物车 → 下单 → 支付 → 商家接单 → 派送 → 完成。
 *
 * <p>只走 HTTP 公开接口，不 mock 内部实现——这样任何一层（鉴权、事务、CAS、金额重算）坏掉都会红。
 */
@SpringBootTest
@AutoConfigureMockMvc
@com.yunshan.testsupport.CleanExtensionTables
class FullLoopE2ETest {

    /**
     * 全部 33 张表：16 张基础表 + W12 的 17 张扩展表。
     *
     * <p>扩展表也要列在这里，原因：这个用例的价值是「建表脚本跑完之后
     * 该有的东西都在」。如果只断言基础 16 张，扩展表漏建了也发现不了，
     * 直到某个业务用例莫名其妙报「表不存在」。
     */
    private static final List<String> EXPECTED_TABLES = Arrays.asList(
            // 基础 16 张
            "user", "address_book", "shopping_cart",
            "employee", "category", "dish", "dish_flavor", "setmeal", "setmeal_dish", "shop_config",
            "orders", "order_detail",
            "payment_record",
            "admin", "operation_log",
            "dish_review",
            // W12 扩展 17 张
            "coupon_template", "coupon", "coupon_use_record",
            "user_points", "user_points_log", "member_level_rule",
            "dish_stock", "stock_soldout_record",
            "rider", "rider_location", "delivery_task",
            "reservation",
            "user_favorite", "user_browse_history",
            "notification",
            "refund_record", "daily_reconciliation");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("① 地基：上下文启动、16 张表就位、金额列为 DECIMAL")
    void baselineShouldBeReady() {
        String version = jdbcTemplate.queryForObject("SELECT VERSION()", String.class);
        assertNotNull(version);
        assertTrue(version.startsWith("8."), "MySQL 版本应为 8.x，实际 " + version);

        List<String> actual = jdbcTemplate.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = DATABASE()",
                String.class);
        Set<String> actualSet = new HashSet<>();
        for (String name : actual) {
            actualSet.add(name.toLowerCase());
        }
        assertEquals(EXPECTED_TABLES.size(), actualSet.size(),
                "表数量应为 " + EXPECTED_TABLES.size() + "，实际 " + actualSet.size() + "：" + actualSet);
        for (String expected : EXPECTED_TABLES) {
            assertTrue(actualSet.contains(expected), "缺少表: " + expected);
        }

        // 金额列必须是 DECIMAL，不能是 FLOAT/DOUBLE（0.1+0.2 ≠ 0.3）。
        //
        // 这里不再断言「固定有几个金额列」—— W12 新增了 refund_record.amount
        // 与 reservation.amount，数量会随业务演进变化，写死数字只会让
        // 每次加表都要改测试。真正要守的是「只要是金额列，就必须是 decimal」。
        List<String> moneyColumns = jdbcTemplate.queryForList(
                "SELECT CONCAT(table_name, '.', column_name, ':', column_type) "
                        + "FROM information_schema.columns WHERE table_schema = DATABASE() "
                        + "AND column_name IN ('amount', 'price')", String.class);
        assertFalse(moneyColumns.isEmpty(), "应该至少有一个金额列");
        for (String col : moneyColumns) {
            assertTrue(col.contains(":decimal("),
                    "金额列必须用 DECIMAL 而不是浮点类型，实际：" + col);
        }
        for (String column : moneyColumns) {
            assertTrue(column.endsWith("decimal(10,2)"), "金额列必须是 DECIMAL(10,2)：" + column);
        }
    }

    @Test
    @DisplayName("② 完整闭环：下单 1→2→3→4→5，金额由后端重算")
    void fullLoopFromOrderToComplete() throws Exception {
        String userToken = loginUser();
        String shopToken = loginShop();

        // 看菜单：拿到宫保鸡丁（28.00）
        mockMvc.perform(get("/api/user/dish/menu").header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data[0].dishes[0].name").exists());

        // 加购物车 2 份
        mockMvc.perform(post("/api/user/cart/add")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dishId\":1,\"number\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(get("/api/user/cart/list").header("Authorization", "Bearer " + userToken))
                .andExpect(jsonPath("$.data.totalNumber").value(2));

        // 下单：前端故意传一个错误金额，必须被拒（金额只信后端）
        String badAmountBody = "{\"addressBookId\":1,\"items\":[{\"dishId\":1,\"number\":2}],"
                + "\"amount\":0.01,\"idempotencyKey\":\"" + UUID.randomUUID() + "\",\"clearCart\":true}";
        mockMvc.perform(post("/api/user/order/submit")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(badAmountBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(600));

        // 正常下单
        String idemKey = "e2e-" + UUID.randomUUID();
        String submitBody = "{\"addressBookId\":1,\"items\":[{\"dishId\":1,\"number\":2}],"
                + "\"amount\":56.00,\"idempotencyKey\":\"" + idemKey + "\",\"clearCart\":true}";
        MvcResult submitResult = mockMvc.perform(post("/api/user/order/submit")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(submitBody))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.amount").value(56.00))
                .andExpect(jsonPath("$.data.status").value(OrderStatus.PENDING_PAY))
                .andReturn();
        long orderId = ((Number) JsonPath.read(submitResult.getResponse().getContentAsString(), "$.data.orderId")).longValue();
        String orderNumber = JsonPath.read(submitResult.getResponse().getContentAsString(), "$.data.number");

        // 同一幂等键重复提交：必须返回同一笔订单，不产生第二笔
        mockMvc.perform(post("/api/user/order/submit")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(submitBody))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.orderId").value(orderId))
                .andExpect(jsonPath("$.data.reused").value(true));
        Integer orderCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM orders WHERE idempotency_key = ?", Integer.class, idemKey);
        assertEquals(1, orderCount == null ? -1 : orderCount.intValue(), "幂等键只应产生一笔订单");

        // 支付：1 → 2
        mockMvc.perform(post("/api/user/order/" + orderId + "/pay")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"payMethod\":1}"))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.status").value(OrderStatus.PENDING_ACCEPT))
                .andExpect(jsonPath("$.data.tradeNo").exists());

        // 重复支付：幂等，不再产生第二条流水
        mockMvc.perform(post("/api/user/order/" + orderId + "/pay")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"payMethod\":1}"))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.reused").value(true));
        Integer payCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM payment_record WHERE order_id = ?", Integer.class, orderId);
        assertEquals(1, payCount == null ? -1 : payCount.intValue(), "一单只允许一条支付流水");

        // 商家接单 → 派送 → 完成
        mockMvc.perform(post("/api/shop/order/" + orderId + "/accept")
                        .header("Authorization", "Bearer " + shopToken))
                .andExpect(jsonPath("$.data.status").value(OrderStatus.ACCEPTED));
        mockMvc.perform(post("/api/shop/order/" + orderId + "/deliver")
                        .header("Authorization", "Bearer " + shopToken))
                .andExpect(jsonPath("$.data.status").value(OrderStatus.DELIVERING));
        mockMvc.perform(post("/api/shop/order/" + orderId + "/complete")
                        .header("Authorization", "Bearer " + shopToken))
                .andExpect(jsonPath("$.data.status").value(OrderStatus.COMPLETED));

        // 顾客侧看到的最终状态
        mockMvc.perform(get("/api/user/order/" + orderId)
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(jsonPath("$.data.order.status").value(OrderStatus.COMPLETED))
                .andExpect(jsonPath("$.data.statusText").value("已完成"))
                .andExpect(jsonPath("$.data.order.number").value(orderNumber));
    }

    @Test
    @DisplayName("③ 非法流转被拒：跳过支付直接接单 / 完成后再派送")
    void illegalTransitionShouldBeRejected() throws Exception {
        String userToken = loginUser();
        String shopToken = loginShop();

        long orderId = submitOrder(userToken, 3, "illegal-" + UUID.randomUUID());

        // 未支付就接单 → CAS 影响 0 行 → 业务失败
        mockMvc.perform(post("/api/shop/order/" + orderId + "/accept")
                        .header("Authorization", "Bearer " + shopToken))
                .andExpect(jsonPath("$.code").value(600));

        // 支付后走完流程
        mockMvc.perform(post("/api/user/order/" + orderId + "/pay")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"payMethod\":1}"))
                .andExpect(jsonPath("$.code").value(200));
        mockMvc.perform(post("/api/shop/order/" + orderId + "/accept")
                        .header("Authorization", "Bearer " + shopToken)).andExpect(jsonPath("$.code").value(200));
        mockMvc.perform(post("/api/shop/order/" + orderId + "/deliver")
                        .header("Authorization", "Bearer " + shopToken)).andExpect(jsonPath("$.code").value(200));
        mockMvc.perform(post("/api/shop/order/" + orderId + "/complete")
                        .header("Authorization", "Bearer " + shopToken)).andExpect(jsonPath("$.code").value(200));

        // 已完成再派送 → 拒绝
        mockMvc.perform(post("/api/shop/order/" + orderId + "/deliver")
                        .header("Authorization", "Bearer " + shopToken))
                .andExpect(jsonPath("$.code").value(600));

        Integer status = jdbcTemplate.queryForObject(
                "SELECT status FROM orders WHERE id = ?", Integer.class, orderId);
        assertEquals(OrderStatus.COMPLETED, status, "非法流转不应改变订单状态");
    }

    @Test
    @DisplayName("④ 菜单与演示数据可读，账号口令为 BCrypt 密文")
    void demoDataShouldBeQueryable() {
        Integer dishCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM dish", Integer.class);
        assertTrue(dishCount != null && dishCount >= 20, "菜品应约 20 条，实际 " + dishCount);

        String employeePwd = jdbcTemplate.queryForObject(
                "SELECT password FROM employee WHERE username = 'shop01'", String.class);
        assertTrue(employeePwd != null && employeePwd.startsWith("$2a$"), "商家口令应为 BCrypt 密文");
    }

    // ------------------------------------------------------------------
    // 辅助
    // ------------------------------------------------------------------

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

    private long submitOrder(String userToken, int dishId, String idemKey) throws Exception {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("dishId", dishId);
        item.put("number", 1);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("addressBookId", 1);
        body.put("items", Arrays.asList(item));
        body.put("idempotencyKey", idemKey);
        body.put("clearCart", false);

        MvcResult result = mockMvc.perform(post("/api/user/order/submit")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return ((Number) JsonPath.read(result.getResponse().getContentAsString(), "$.data.orderId")).longValue();
    }
}
