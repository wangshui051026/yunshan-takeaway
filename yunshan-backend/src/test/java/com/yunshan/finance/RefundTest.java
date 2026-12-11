package com.yunshan.finance;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import com.yunshan.common.constant.OrderStatus;
import com.yunshan.finance.service.RefundService;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * 财务模块 · 退款（{@code RefundService} 的六条硬规则）。
 *
 * <p>每条用例都断言<b>副作用</b>，不只断言 {@code code=200}：
 * 「状态真的变成 7 了吗」「退款流水真的多了一行吗」「金额对不对」。
 * 只断言成功码的测试，在实现什么都不做时照样绿——这是项目踩过的坑。
 *
 * <p>退款的价值全在"不能多退、不能重复退"，所以用例的重心是<b>拒绝路径</b>。
 */
@SpringBootTest
@AutoConfigureMockMvc
@com.yunshan.testsupport.CleanExtensionTables
class RefundTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private RefundService refundService;

    private String shopToken;
    private String userToken;
    private int seq;

    @BeforeEach
    void setUp() throws Exception {
        // 本类只关心退款，不关心库存。显式把用到的菜设为不限量：
        // W14 把库存接进下单后，前面测试残留的限量会让这里的下单被拒，
        // 失败信息看起来像「退款坏了」，实际是「没菜可买」。
        resetStockToUnlimited();
        shopToken = login("/api/shop/auth/login", "{\"username\":\"shop01\",\"password\":\"123456\"}");
        userToken = login("/api/user/auth/login", "{\"phone\":\"13800138000\",\"code\":\"1234\"}");
        seq = (int) (System.currentTimeMillis() % 100000);
    }

    // ---------------- 1. 退款成功，状态变 7 ----------------

    @Test
    @DisplayName("退款成功：订单状态变成 7 已退款，并带回退款单号")
    void shouldRefundAndMarkOrderRefunded() throws Exception {
        long orderId = paidOrder();
        assertEquals(OrderStatus.PENDING_ACCEPT, orderStatus(orderId), "退款前应为待接单");

        MvcResult result = refund(orderId, "菜卖完了")
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.amount").isNumber())
                .andExpect(jsonPath("$.data.refundNo").isString())
                .andExpect(jsonPath("$.data.operatorType").value(1))
                .andReturn();

        // 副作用 1：订单状态真的变成 7
        assertEquals(OrderStatus.REFUNDED, orderStatus(orderId), "退款后订单状态应为 7 已退款");

        // 副作用 2：退款单号格式 RF + 14 位时间 + 4 位随机
        String refundNo = objectMapper.readTree(result.getResponse().getContentAsString())
                .get("data").get("refundNo").asText();
        assertTrue(refundNo.startsWith("RF"), "退款单号应以 RF 开头，实际 " + refundNo);
        assertEquals("RF".length() + 14 + 4, refundNo.length(), "退款单号长度应为 20，实际 " + refundNo);
    }

    // ---------------- 2. 待付款不能退 ----------------

    @Test
    @DisplayName("待付款（1）不能退款：提示没有钱可退，且不写退款流水")
    void shouldRejectUnpaidOrder() throws Exception {
        long orderId = unpaidOrder();
        int before = refundRowCount(orderId);

        refund(orderId, "想退")
                .andExpect(jsonPath("$.code").value(600))
                .andExpect(jsonPath("$.msg").value(containsString("还没付款")));

        assertEquals(OrderStatus.PENDING_PAY, orderStatus(orderId), "待付款单不应被改动");
        assertEquals(before, refundRowCount(orderId), "被拒绝的退款不应留下流水");
    }

    // ---------------- 3. 已完成不能退 ----------------

    @Test
    @DisplayName("已完成（5）不能退款：提示走售后流程，状态保持 5")
    void shouldRejectCompletedOrder() throws Exception {
        long orderId = paidOrder();
        action(orderId, "accept");
        action(orderId, "deliver");
        action(orderId, "complete");
        assertEquals(OrderStatus.COMPLETED, orderStatus(orderId), "前置条件：订单应已完成");

        refund(orderId, "想退")
                .andExpect(jsonPath("$.code").value(600))
                .andExpect(jsonPath("$.msg").value(containsString("已完成")));

        assertEquals(OrderStatus.COMPLETED, orderStatus(orderId), "已完成的订单不应被退款改动");
        assertEquals(0, refundRowCount(orderId), "已完成单不应产生退款流水");
    }

    // ---------------- 4. 重复退款被拒 ----------------

    @Test
    @DisplayName("重复退款被拒：一单只退一次，第二次报错且只有一条流水")
    void shouldRejectDuplicateRefund() throws Exception {
        long orderId = paidOrder();
        refund(orderId, "第一次退").andExpect(jsonPath("$.code").value(200));

        refund(orderId, "再点一次")
                .andExpect(jsonPath("$.code").value(600))
                .andExpect(jsonPath("$.msg").value(containsString("已经退过款")));

        assertEquals(1, refundRowCount(orderId), "退款流水只能有一条（uk_refund_order 兜底）");
    }

    // ---------------- 5. 退款金额正确 ----------------

    @Test
    @DisplayName("退款金额 = 实际支付额，不是订单原价金额")
    void shouldRefundActualPaidAmount() throws Exception {
        long orderId = paidOrder();
        BigDecimal paid = paidAmount(orderId);

        MvcResult result = refund(orderId, "金额校验")
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        BigDecimal refunded = objectMapper.readTree(result.getResponse().getContentAsString())
                .get("data").get("amount").decimalValue();

        assertEquals(0, paid.compareTo(refunded), "退款金额应等于支付流水金额 " + paid + "，实际 " + refunded);
        assertEquals(0, paid.compareTo(recordAmount(orderId)),
                "落库金额应与支付流水一致，实际 " + recordAmount(orderId));

        // 统计口径：区间退款总额 >= 这一笔，笔数 >= 1
        RefundService.RefundStats stats = refundService.stats(
                java.time.LocalDate.now(), java.time.LocalDate.now());
        assertTrue(stats.getRefundCount() >= 1, "当日退款笔数应至少 1");
        assertTrue(stats.getTotalAmount().compareTo(paid) >= 0, "当日退款总额应不少于这一笔");
    }

    // ---------------- 6. 退款记录落库 ----------------

    @Test
    @DisplayName("退款记录落库：订单号/金额/原因/操作人/单号齐全，且出现在退款列表里")
    void shouldPersistRefundRecord() throws Exception {
        long orderId = paidOrder();
        String orderNumber = orderNumber(orderId);
        refund(orderId, "厨房设备坏了").andExpect(jsonPath("$.code").value(200));

        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT order_id, order_number, amount, reason, operator_type, refund_no "
                        + "FROM refund_record WHERE order_id = ?", orderId);
        assertEquals(orderId, ((Number) row.get("order_id")).longValue());
        assertEquals(orderNumber, row.get("order_number"), "订单号快照应落库");
        assertEquals("厨房设备坏了", row.get("reason"), "退款原因应原样落库");
        assertEquals(1, ((Number) row.get("operator_type")).intValue(), "商家发起时 operator_type 应为 1");
        assertNotNull(row.get("refund_no"), "退款单号不能为空");
        assertTrue(((BigDecimal) row.get("amount")).compareTo(BigDecimal.ZERO) > 0, "退款金额应大于 0");

        // 出现在退款列表里，并且字段完整
        MvcResult list = mockMvc.perform(withToken(get("/api/shop/finance/refunds"), shopToken)
                        .param("from", java.time.LocalDate.now().toString())
                        .param("to", java.time.LocalDate.now().toString()))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode data = objectMapper.readTree(list.getResponse().getContentAsString()).get("data");
        boolean found = false;
        for (JsonNode item : data) {
            if (item.get("orderId").asLong() == orderId) {
                found = true;
                assertEquals("商家", item.get("operatorTypeText").asText(), "操作方应翻译成中文");
                assertEquals(0, item.get("amount").decimalValue()
                        .compareTo(paidAmount(orderId)), "列表里的金额应与支付一致");
                break;
            }
        }
        assertTrue(found, "退款记录应出现在 /api/shop/finance/refunds 的结果里");
    }

    // ---------------- 附加：状态 3 / 4 也能退 ----------------

    @Test
    @DisplayName("已接单（3）与派送中（4）都能退款，退款后都变 7")
    void shouldRefundAcceptedAndDelivering() throws Exception {
        long accepted = paidOrder();
        action(accepted, "accept");
        refund(accepted, "厨房设备坏了").andExpect(jsonPath("$.code").value(200));
        // 退款接口返回的是退款流水，订单状态要看库（副作用断言）
        assertEquals(OrderStatus.REFUNDED, orderStatus(accepted), "已接单退款后应为 7");

        long delivering = paidOrder();
        action(delivering, "accept");
        action(delivering, "deliver");
        refund(delivering, "骑手事故").andExpect(jsonPath("$.code").value(200));
        assertEquals(OrderStatus.REFUNDED, orderStatus(delivering), "派送中退款后应为 7");
    }

    // ---------------- 附加：原因留空也有可读文案 ----------------

    @Test
    @DisplayName("退款原因留空时补默认文案，流水里不留空白")
    void shouldFillDefaultReason() throws Exception {
        long orderId = paidOrder();
        mockMvc.perform(withToken(post("/api/shop/finance/refund"), shopToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + orderId + "}"))
                .andExpect(jsonPath("$.code").value(200));

        String reason = jdbcTemplate.queryForObject(
                "SELECT reason FROM refund_record WHERE order_id = ?", String.class, orderId);
        assertNotNull(reason, "原因不能为 null");
        assertTrue(reason.trim().length() > 0, "原因不能是空串");
    }

    // ---------------- 工具 ----------------

    /**
     * 把菜品 1 的今日库存设为不限量。
     *
     * <p>{@code total_stock = 0} 在库存模块里的语义就是「不限量」，
     * 所以这条 UPDATE 不是在「清库存」，是在声明「这道菜随便买」。
     */
    private void resetStockToUnlimited() {
        try {
            jdbcTemplate.update("UPDATE dish_stock SET total_stock = 0, sold_count = 0, soldout = 0 "
                    + "WHERE dish_id IN (1, 17, 18)");
        } catch (Exception e) {
            // 表不存在时忽略（纯财务测试不依赖库存模块）
        }
    }

    private String login(String url, String body) throws Exception {
        MvcResult result = mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.token");
    }

    private MockHttpServletRequestBuilder withToken(MockHttpServletRequestBuilder builder, String token) {
        return builder.header("Authorization", "Bearer " + token);
    }

    /** 下一笔已支付（状态 2）订单。 */
    private long paidOrder() throws Exception {
        long orderId = unpaidOrder();
        mockMvc.perform(withToken(post("/api/user/order/" + orderId + "/pay"), userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"payMethod\":1}"))
                .andExpect(jsonPath("$.code").value(200));
        return orderId;
    }

    /** 下一笔待付款订单。 */
    private long unpaidOrder() throws Exception {
        String key = "fin-refund-" + seq + "-" + (++seq);
        MvcResult sub = mockMvc.perform(withToken(post("/api/user/order/submit"), userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[{\"dishId\":1,\"number\":1}],\"idempotencyKey\":\"" + key + "\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(sub.getResponse().getContentAsString())
                .get("data").get("orderId").asLong();
    }

    private ResultActions action(long orderId, String name) throws Exception {
        return mockMvc.perform(withToken(post("/api/shop/order/" + orderId + "/" + name), shopToken))
                .andExpect(jsonPath("$.code").value(200));
    }

    private ResultActions refund(long orderId, String reason) throws Exception {
        return mockMvc.perform(withToken(post("/api/shop/finance/refund"), shopToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"orderId\":" + orderId + ",\"reason\":\"" + reason + "\"}"));
    }

    private int orderStatus(long orderId) {
        Integer status = jdbcTemplate.queryForObject(
                "SELECT status FROM orders WHERE id = ?", Integer.class, orderId);
        return status == null ? -1 : status;
    }

    private String orderNumber(long orderId) {
        return jdbcTemplate.queryForObject("SELECT number FROM orders WHERE id = ?", String.class, orderId);
    }

    private BigDecimal paidAmount(long orderId) {
        List<BigDecimal> list = jdbcTemplate.queryForList(
                "SELECT amount FROM payment_record WHERE order_id = ? AND status = 1",
                BigDecimal.class, orderId);
        return list.isEmpty() ? null : list.get(0);
    }

    private BigDecimal recordAmount(long orderId) {
        List<BigDecimal> list = jdbcTemplate.queryForList(
                "SELECT amount FROM refund_record WHERE order_id = ?", BigDecimal.class, orderId);
        return list.isEmpty() ? null : list.get(0);
    }

    private int refundRowCount(long orderId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM refund_record WHERE order_id = ?", Integer.class, orderId);
        return count == null ? 0 : count;
    }
}
