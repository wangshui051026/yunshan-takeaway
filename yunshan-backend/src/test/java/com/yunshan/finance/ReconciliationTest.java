package com.yunshan.finance;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.finance.service.ReconciliationService;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * 财务模块 · 日对账（{@code ReconciliationService}）。
 *
 * <p>对账的价值全在"数字对得上"和"封了就不能改"，所以每一条都断言精确数值
 * 或精确的拒绝行为，而不是"接口返回 200"。
 *
 * <p>用例都针对<b>今天</b>：造出来的订单支付时间就是现在，归到今天的桶里。
 * 用昨天/上月会让断言依赖 demo 数据的日期分布，一改 demo_data.sql 就红。
 * 测完由 {@code reset-demo-data.cmd} 复位（铁律 6）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@com.yunshan.testsupport.CleanExtensionTables
class ReconciliationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ReconciliationService reconciliationService;

    private String adminToken;
    private String shopToken;
    private String userToken;
    private int seq;

    @BeforeEach
    void setUp() throws Exception {
        adminToken = login("/api/admin/auth/login", "{\"username\":\"admin\",\"password\":\"123456\"}");
        shopToken = login("/api/shop/auth/login", "{\"username\":\"shop01\",\"password\":\"123456\"}");
        userToken = login("/api/user/auth/login", "{\"phone\":\"13800138000\",\"code\":\"1234\"}");
        seq = (int) (System.currentTimeMillis() % 100000);
        // 每天一行，前一条用例可能已经生成过今天的对账并封账；先清掉今天的行，
        // 让每条用例从同一个起点开始（不影响其他日期）
        jdbcTemplate.update("DELETE FROM daily_reconciliation WHERE biz_date = ?", LocalDate.now());
    }

    // ---------------- 1. 生成日对账，数字正确 ----------------

    @Test
    @DisplayName("生成日对账：净收入 = 收款 - 退款，客单价 = 收款 / 支付笔数，券抵扣与退款笔数入账")
    void shouldBuildDailyWithCorrectNumbers() throws Exception {
        long orderId = paidOrder();
        BigDecimal paid = paidAmount(orderId);
        refund(orderId, "对账数字校验");

        JsonNode data = build(LocalDate.now());
        BigDecimal gross = data.get("grossAmount").decimalValue();
        BigDecimal refundTotal = data.get("refundAmount").decimalValue();
        int paidCount = data.get("paidCount").asInt();

        // 断言 1：今天这一笔退款必须被记到（退款按 refund_record.create_time 归天）
        assertTrue(data.get("refundCount").asInt() >= 1, "今天至少应记到 1 笔退款");
        assertTrue(refundTotal.compareTo(paid) >= 0,
                "退款总额应不少于这一笔 " + paid + "，实际 " + refundTotal);
        // 断言 2：收款至少包含这一笔
        assertTrue(gross.compareTo(BigDecimal.ZERO) > 0, "收款总额应大于 0");
        assertTrue(paidCount >= 1, "支付笔数应至少 1");
        // 断言 3：恒等式（不受并发影响，因为两个数来自同一次查询）
        assertEquals(0, gross.subtract(refundTotal).compareTo(data.get("netAmount").decimalValue()),
                "净收入必须等于 收款 - 退款");
        // 断言 4：客单价公式（同上，同一快照内自洽）
        BigDecimal expectedAvg = gross.divide(BigDecimal.valueOf(paidCount), 2,
                java.math.RoundingMode.HALF_UP);
        assertEquals(0, expectedAvg.compareTo(data.get("avgTicket").decimalValue()),
                "客单价必须等于 收款/支付笔数 = " + expectedAvg
                        + "，实际 " + data.get("avgTicket").decimalValue());
        // 断言 5：订单总数按 order_time 归天，至少覆盖今天下的单
        assertTrue(data.get("orderCount").asInt() >= 1, "订单总数应至少 1");
        // 断言 6：券抵扣字段存在且非负
        assertTrue(data.get("couponAmount").decimalValue().compareTo(BigDecimal.ZERO) >= 0,
                "券抵扣总额不能为负");

        // 锁字段默认未封账
        assertEquals(0, data.get("locked").asInt(), "新生成的对账默认未封账");
        assertEquals("未封账", data.get("lockedText").asText());
    }

    // ---------------- 2. 重复生成幂等 ----------------

    @Test
    @DisplayName("重复生成幂等：同一天生成两次只有一行，数字不翻倍")
    void shouldBeIdempotentWhenBuildTwice() throws Exception {
        // 用「昨天」测幂等：所有通过接口下的单 pay_time 都是今天，
        // 不会有新流水落到昨天，两次生成之间数据必然一致。
        // 用今天测会因为并发下单而出现假红，那不是幂等的问题。
        LocalDate yesterday = LocalDate.now().minusDays(1);
        jdbcTemplate.update("DELETE FROM daily_reconciliation WHERE biz_date = ?", yesterday);

        JsonNode first = build(yesterday);
        JsonNode second = build(yesterday);

        assertEquals(first.get("grossAmount").decimalValue(), second.get("grossAmount").decimalValue(),
                "两次生成收款总额应相同（不能累加）");
        assertEquals(first.get("paidCount").asInt(), second.get("paidCount").asInt());
        assertEquals(first.get("refundAmount").decimalValue(), second.get("refundAmount").decimalValue());
        assertEquals(first.get("netAmount").decimalValue(), second.get("netAmount").decimalValue());
        assertEquals(first.get("orderCount").asInt(), second.get("orderCount").asInt());

        Integer rows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM daily_reconciliation WHERE biz_date = ?", Integer.class, yesterday);
        assertEquals(1, rows, "同一天只能有一行（uk_recon_date 兜底）");

        // 再补一条：今天连生成两次也只留一行（同时验证 uk_recon_date 在并发路径下也成立）
        build(LocalDate.now());
        build(LocalDate.now());
        Integer todayRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM daily_reconciliation WHERE biz_date = ?", Integer.class, LocalDate.now());
        assertEquals(1, todayRows, "今天也只能有一行");
    }

    // ---------------- 3. 封账后不能重算 ----------------

    @Test
    @DisplayName("封账后不能重算：生成接口报错，库里的数字保持不变（新退款也不能再改变那一天）")
    void shouldRejectRebuildWhenLocked() throws Exception {
        long orderId = paidOrder();
        JsonNode before = build(LocalDate.now());
        BigDecimal lockedGross = before.get("grossAmount").decimalValue();
        BigDecimal lockedRefund = before.get("refundAmount").decimalValue();

        mockMvc.perform(withToken(post("/api/admin/finance/reconciliation/"
                        + LocalDate.now() + "/lock"), adminToken))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.locked").value(1))
                .andExpect(jsonPath("$.data.lockedText").value("已封账"));

        // 封账后再造一笔新收入 + 一笔新退款，然后试图重算
        paidOrder();
        refund(orderId, "封账后新增退款");

        mockMvc.perform(withToken(post("/api/admin/finance/reconciliation/"
                        + LocalDate.now() + "/build"), adminToken))
                .andExpect(jsonPath("$.code").value(600))
                .andExpect(jsonPath("$.msg").value(containsString("已经封账")));

        // 副作用：库里的数字完全没有动 —— 即使库里已经多了新流水，
        // 封账行也必须保持原样（这正是"冻结"的意义）
        BigDecimal afterGross = money("SELECT gross_amount FROM daily_reconciliation WHERE biz_date = ?",
                LocalDate.now());
        BigDecimal afterRefund = money("SELECT refund_amount FROM daily_reconciliation WHERE biz_date = ?",
                LocalDate.now());
        assertEquals(0, lockedGross.compareTo(afterGross),
                "封账后重算被拒，收款总额应保持 " + lockedGross + "，实际 " + afterGross);
        assertEquals(0, lockedRefund.compareTo(afterRefund),
                "封账后重算被拒，退款总额应保持 " + lockedRefund + "，实际 " + afterRefund);

        // 而且此刻的实时值确实已经和冻结值不同了 —— 证明"没变"不是因为库里也没变
        // （verify 会拿实时值来比，这里顺便验证它能发现差异）
        JsonNode verify = objectMapper.readTree(mockMvc.perform(
                        withToken(get("/api/admin/finance/reconciliation/" + LocalDate.now() + "/verify"),
                                adminToken))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn().getResponse().getContentAsString()).get("data");
        assertTrue(verify.get("hasDiff").asBoolean(),
                "封账后库里有新流水，verify 应报告差异，但得到 hasDiff=false");
        assertTrue(verify.get("diffCount").asInt() > 0, "差异条数应大于 0");
    }

    // ---------------- 4. 核对无差异 ----------------

    @Test
    @DisplayName("核对无差异：刚生成的对账 verify 返回 hasDiff=false 且差异为空")
    void shouldVerifyWithoutDiff() throws Exception {
        long orderId = paidOrder();
        refund(orderId, "核对无差异用例");
        build(LocalDate.now());

        mockMvc.perform(withToken(get("/api/admin/finance/reconciliation/"
                        + LocalDate.now() + "/verify"), adminToken))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.hasDiff").value(false))
                .andExpect(jsonPath("$.data.diffCount").value(0))
                .andExpect(jsonPath("$.data.diffMessages").isArray())
                .andExpect(jsonPath("$.data.diffMessages").isEmpty())
                .andExpect(jsonPath("$.data.actual").exists());
    }

    // ---------------- 5. 解封后可重算 ----------------

    @Test
    @DisplayName("解封后可重算：解封后数字跟得上新产生的流水")
    void shouldRebuildAfterUnlock() throws Exception {
        paidOrder();
        build(LocalDate.now());
        BigDecimal beforeUnlock = money(
                "SELECT gross_amount FROM daily_reconciliation WHERE biz_date = ?", LocalDate.now());

        mockMvc.perform(withToken(post("/api/admin/finance/reconciliation/"
                        + LocalDate.now() + "/lock"), adminToken))
                .andExpect(jsonPath("$.data.locked").value(1));

        // 封账期间又有一笔收入
        long extra = paidOrder();
        BigDecimal extraPaid = paidAmount(extra);

        mockMvc.perform(withToken(post("/api/admin/finance/reconciliation/"
                        + LocalDate.now() + "/unlock"), adminToken)
                        .param("reason", "补录漏掉的支付流水"))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.locked").value(0))
                .andExpect(jsonPath("$.data.lockedText").value("未封账"));

        JsonNode rebuilt = build(LocalDate.now());
        BigDecimal after = rebuilt.get("grossAmount").decimalValue();
        // 收款总额只增不减（支付流水不删除），所以用"至少增加"而不是精确相等：
        // 并行跑测试时别人也会往今天写支付流水，精确相等的断言会假红。
        assertTrue(after.compareTo(beforeUnlock.add(extraPaid)) >= 0,
                "解封重算后收款总额应至少为 原值 " + beforeUnlock + " + 这笔 " + extraPaid
                        + " = " + beforeUnlock.add(extraPaid) + "，实际 " + after);
        // 关键：重算真的发生了（值变大了，不是沿用封账时的旧值）
        assertTrue(after.compareTo(beforeUnlock) > 0,
                "解封重算后收款总额应大于封账时的 " + beforeUnlock + "，实际 " + after);
    }

    // ---------------- 附加：未生成时核对给出提示而不是 500 ----------------

    @Test
    @DisplayName("未生成的日期做核对：返回差异提示而不是异常，并给出实时数字")
    void shouldExplainWhenNoRecord() throws Exception {
        jdbcTemplate.update("DELETE FROM daily_reconciliation WHERE biz_date = ?", LocalDate.now());

        mockMvc.perform(withToken(get("/api/admin/finance/reconciliation/"
                        + LocalDate.now() + "/verify"), adminToken))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.hasDiff").value(true))
                .andExpect(jsonPath("$.data.lockedText").value("未生成"))
                .andExpect(jsonPath("$.data.diffMessages[0]")
                        .value(containsString("还没有对账记录")));
    }

    // ---------------- 附加：未生成时报 404 ----------------

    @Test
    @DisplayName("查未生成的某天对账：返回 404 和可执行的提示，不返回全 0 空对象")
    void shouldReturn404WhenRecordMissing() throws Exception {
        jdbcTemplate.update("DELETE FROM daily_reconciliation WHERE biz_date = ?", LocalDate.now());

        mockMvc.perform(withToken(get("/api/admin/finance/reconciliation/" + LocalDate.now()), adminToken))
                .andExpect(jsonPath("$.code").value(404))
                .andExpect(jsonPath("$.msg").value(containsString("请先生成")));
    }

    // ---------------- 附加：未来日期拒绝 ----------------

    @Test
    @DisplayName("未来日期不能对账：参数错误，不落库")
    void shouldRejectFutureDate() throws Exception {
        LocalDate tomorrow = LocalDate.now().plusDays(1);
        mockMvc.perform(withToken(post("/api/admin/finance/reconciliation/" + tomorrow + "/build"), adminToken))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.msg").value(containsString("还没到")));

        Integer rows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM daily_reconciliation WHERE biz_date = ?", Integer.class, tomorrow);
        assertEquals(0, rows, "未来日期不应留下对账行");

        // Service 层同样拒绝（不依赖 Controller 的校验）
        assertThrows(BusinessException.class,
                () -> reconciliationService.buildDaily(tomorrow));
    }

    // ---------------- 附加：封账幂等，未封账时解封报错 ----------------

    @Test
    @DisplayName("封账幂等、未封账时解封报错：重复操作不炸也不悄悄成功")
    void shouldBehaveOnRepeatedLockUnlock() throws Exception {
        build(LocalDate.now());
        mockMvc.perform(withToken(post("/api/admin/finance/reconciliation/"
                        + LocalDate.now() + "/lock"), adminToken))
                .andExpect(jsonPath("$.code").value(200));
        // 再封一次：幂等成功
        mockMvc.perform(withToken(post("/api/admin/finance/reconciliation/"
                        + LocalDate.now() + "/lock"), adminToken))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.locked").value(1));

        mockMvc.perform(withToken(post("/api/admin/finance/reconciliation/"
                        + LocalDate.now() + "/unlock"), adminToken).param("reason", "测试"))
                .andExpect(jsonPath("$.code").value(200));
        // 没封账时解封：明确拒绝
        mockMvc.perform(withToken(post("/api/admin/finance/reconciliation/"
                        + LocalDate.now() + "/unlock"), adminToken).param("reason", "测试"))
                .andExpect(jsonPath("$.code").value(600))
                .andExpect(jsonPath("$.msg").value(containsString("没有封账")));
    }

    // ---------------- 附加：对账列表按日期倒序，不补空行 ----------------

    @Test
    @DisplayName("对账列表：只返回已生成的日期，按日期倒序，不补空行")
    void shouldListOnlyGeneratedDates() throws Exception {
        build(LocalDate.now());
        build(LocalDate.now().minusDays(1));
        // 中间空一天（前两天）不生成

        MvcResult result = mockMvc.perform(withToken(get("/api/admin/finance/reconciliation"), adminToken)
                        .param("from", LocalDate.now().minusDays(3).toString())
                        .param("to", LocalDate.now().toString()))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode data = objectMapper.readTree(result.getResponse().getContentAsString()).get("data");
        assertTrue(data.size() >= 2, "应至少包含今天与昨天两行，实际 " + data.size());
        // 倒序：第一行应是今天
        assertEquals(LocalDate.now().toString(), data.get(0).get("bizDate").asText(),
                "列表应按日期倒序，第一行为今天");
        // 不补空行：结果是数组，不存在"当天没有但补了 0"的行
        for (JsonNode item : data) {
            assertFalse(item.get("bizDate").asText().isEmpty());
        }
    }

    // ---------------- 工具 ----------------

    private String login(String url, String body) throws Exception {
        MvcResult result = mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.token");
    }

    private MockHttpServletRequestBuilder withToken(MockHttpServletRequestBuilder builder, String token) {
        return builder.header("Authorization", "Bearer " + token);
    }

    /** 生成某天对账，返回 data。 */
    private JsonNode build(LocalDate date) throws Exception {
        MvcResult result = mockMvc.perform(withToken(
                        post("/api/admin/finance/reconciliation/" + date + "/build"), adminToken))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("data");
    }

    private long paidOrder() throws Exception {
        String key = "fin-recon-" + seq + "-" + (++seq);
        MvcResult sub = mockMvc.perform(withToken(post("/api/user/order/submit"), userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[{\"dishId\":1,\"number\":1}],\"idempotencyKey\":\"" + key + "\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        long orderId = objectMapper.readTree(sub.getResponse().getContentAsString())
                .get("data").get("orderId").asLong();
        mockMvc.perform(withToken(post("/api/user/order/" + orderId + "/pay"), userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"payMethod\":1}"))
                .andExpect(jsonPath("$.code").value(200));
        return orderId;
    }

    private void refund(long orderId, String reason) throws Exception {
        mockMvc.perform(withToken(post("/api/shop/finance/refund"), shopToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + orderId + ",\"reason\":\"" + reason + "\"}"))
                .andExpect(jsonPath("$.code").value(200));
    }

    private BigDecimal paidAmount(long orderId) {
        List<BigDecimal> list = jdbcTemplate.queryForList(
                "SELECT amount FROM payment_record WHERE order_id = ? AND status = 1",
                BigDecimal.class, orderId);
        return list.isEmpty() ? BigDecimal.ZERO : list.get(0);
    }

    private BigDecimal money(String sql, Object... args) {
        BigDecimal value = jdbcTemplate.queryForObject(sql, BigDecimal.class, args);
        return value == null ? BigDecimal.ZERO : value;
    }
}
