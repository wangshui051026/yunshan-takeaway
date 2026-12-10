package com.yunshan.finance;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import com.yunshan.finance.service.FinanceReportService;
import org.junit.jupiter.api.AfterEach;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 财务模块 · 报表（{@code FinanceReportService} + 两个 Controller）。
 *
 * <p>报表的测试重点不是"有数"，而是<b>形状固定</b>与<b>口径一致</b>：
 * 时段分布必须是 24 项、星期规律必须是 7 项、分类必须按金额倒序、CSV 必须有表头。
 * 这几条一旦破了，前端图表不会报错，只会静默给出错误的图——比崩溃更难发现。
 */
@SpringBootTest
@AutoConfigureMockMvc
@com.yunshan.testsupport.CleanExtensionTables
class FinanceReportTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private FinanceReportService financeReportService;

    private String shopToken;
    private String adminToken;
    private String userToken;
    private int seq;

    /** 本次测试造出来的临时用户，@AfterEach 统一清理。 */
    private final java.util.List<Long> tempUserIds = new java.util.ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        shopToken = login("/api/shop/auth/login", "{\"username\":\"shop01\",\"password\":\"123456\"}");
        adminToken = login("/api/admin/auth/login", "{\"username\":\"admin\",\"password\":\"123456\"}");
        userToken = login("/api/user/auth/login", "{\"phone\":\"13800138000\",\"code\":\"1234\"}");
        seq = (int) (System.currentTimeMillis() % 100000);
    }

    /**
     * 清理本次测试造的数据。
     *
     * <p><b>为什么必须放在 @AfterEach 而不是用例末尾</b>：
     * 用例断言失败时末尾的清理不会执行，脏数据就留下了；
     * 下一次运行读到它，「全新用户」的前提被破坏，于是又失败 ——
     * 一次失败会自我放大成永久失败。这是测试清理最容易被忽略的地方。
     */
    @AfterEach
    void tearDown() {
        for (Long uid : tempUserIds) {
            try {
                jdbcTemplate.update("DELETE FROM order_detail WHERE order_id IN "
                        + "(SELECT id FROM orders WHERE user_id = ?)", uid);
                jdbcTemplate.update("DELETE FROM payment_record WHERE order_id IN "
                        + "(SELECT id FROM orders WHERE user_id = ?)", uid);
                jdbcTemplate.update("DELETE FROM orders WHERE user_id = ?", uid);
                jdbcTemplate.update("DELETE FROM address_book WHERE user_id = ?", uid);
                jdbcTemplate.update("DELETE FROM shopping_cart WHERE user_id = ?", uid);
                jdbcTemplate.update("DELETE FROM user_points WHERE user_id = ?", uid);
                jdbcTemplate.update("DELETE FROM user_points_log WHERE user_id = ?", uid);
                jdbcTemplate.update("DELETE FROM user WHERE id = ?", uid);
            } catch (Exception e) {
                System.err.println("[FinanceReportTest] 清理用户 " + uid + " 失败: " + e.getMessage());
            }
        }
        tempUserIds.clear();
    }

    // ---------------- 1. 看板有数据 ----------------

    @Test
    @DisplayName("财务看板：今日/本周/本月三段齐全，净收入 = 收款 - 退款，且下单后今日收款随之增加")
    void dashboardShouldCarryThreePeriods() throws Exception {
        JsonNode before = dashboard();
        BigDecimal beforeGross = before.at("/today/grossAmount").decimalValue();
        BigDecimal beforeRefund = before.at("/today/refundAmount").decimalValue();

        long orderId = paidOrder();
        BigDecimal paid = paidAmount(orderId);

        JsonNode data = dashboard();
        // 三段都在，且各自带环比文案
        for (String key : new String[]{"today", "thisWeek", "thisMonth"}) {
            JsonNode period = data.get(key);
            assertNotNull(period, key + " 段必须存在");
            assertTrue(period.hasNonNull("grossAmount"), key + " 必须有收款总额");
            assertTrue(period.hasNonNull("netAmount"), key + " 必须有净收入");
            assertTrue(period.hasNonNull("avgTicket"), key + " 必须有客单价");
            assertTrue(period.hasNonNull("refundRate"), key + " 必须有退款率");
            assertFalse(period.get("compareText").asText().isEmpty(), key + " 必须有环比说明文案");
        }

        // 口径：净收入 = 收款 - 退款（同一快照内恒等，不受并发影响）
        JsonNode today = data.get("today");
        assertEquals(0, today.get("grossAmount").decimalValue()
                        .subtract(today.get("refundAmount").decimalValue())
                        .compareTo(today.get("netAmount").decimalValue()),
                "今日净收入应等于 收款 - 退款");

        // 副作用：收款总额只会随支付增加，不会减少（支付流水不删除），
        // 所以断言"增量 >= 这一笔"在并行测试下也成立。
        // 刻意不断言 netAmount 的精确增量：别人同时退款会把净收入拉低，
        // 那条断言会变成假红，而它想验证的其实只是"这笔钱进来了"。
        BigDecimal grossDelta = today.get("grossAmount").decimalValue().subtract(beforeGross);
        assertTrue(grossDelta.compareTo(paid) >= 0,
                "今日收款应至少增加 " + paid + "，实际增加 " + grossDelta);
        // 退款总额只增不减（退款流水不删除）
        assertTrue(today.get("refundAmount").decimalValue().compareTo(beforeRefund) >= 0,
                "今日退款总额不应减少（退款流水只增不减）");
        assertTrue(data.get("alerts").isArray(), "alerts 必须是数组（无异常时为空数组）");
    }

    // ---------------- 2. 趋势按天聚合 ----------------

    @Test
    @DisplayName("趋势按天聚合：区间内每天一个点、日期升序、无数据的天补 0")
    void trendShouldCoverEveryDay() throws Exception {
        paidOrder();
        LocalDate from = LocalDate.now().minusDays(6);
        LocalDate to = LocalDate.now();

        MvcResult result = mockMvc.perform(withToken(get("/api/shop/finance/trend"), shopToken)
                        .param("from", from.toString())
                        .param("to", to.toString())
                        .param("granularity", "day"))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode points = objectMapper.readTree(result.getResponse().getContentAsString()).get("data");

        assertEquals(7, points.size(), "7 天区间应给出 7 个点（缺的天补 0）");
        String prev = null;
        for (JsonNode point : points) {
            String date = point.get("date").asText();
            assertEquals(10, date.length(), "天粒度 date 应为 yyyy-MM-dd，实际 " + date);
            assertTrue(point.hasNonNull("orderCount"), "每个点都要有单量（补 0 而不是缺字段）");
            assertTrue(point.hasNonNull("amount"), "每个点都要有订单金额");
            assertTrue(point.hasNonNull("refundAmount"), "每个点都要有退款额");
            assertTrue(point.hasNonNull("netAmount"), "每个点都要有净收入");
            // 净收入允许为负（某天退款多过收款），但必须满足 netAmount + refundAmount >= 0
            // —— 因为 netAmount = 收款 - 退款，收款不可能是负数
            assertTrue(point.get("netAmount").decimalValue()
                            .add(point.get("refundAmount").decimalValue())
                            .compareTo(BigDecimal.ZERO) >= 0,
                    "净收入 + 退款额应等于当日收款，不能为负：" + point);
            if (prev != null) {
                assertTrue(prev.compareTo(date) < 0, "点必须按日期升序，前一" + prev + " 当前 " + date);
            }
            prev = date;
        }
        // 今天这个点应包含刚下的单
        JsonNode todayPoint = points.get(points.size() - 1);
        assertEquals(LocalDate.now().toString(), todayPoint.get("date").asText());
        assertTrue(todayPoint.get("orderCount").asInt() >= 1, "今天应至少有 1 单");
    }

    // ---------------- 3. 时段分布 24 项 ----------------

    @Test
    @DisplayName("时段分布：固定 24 项、小时从 0 到 23 连续、占比合计约 100")
    void hourlyShouldAlwaysReturn24Items() throws Exception {
        paidOrder();
        MvcResult result = mockMvc.perform(withToken(get("/api/shop/finance/hourly"), shopToken)
                        .param("date", LocalDate.now().toString()))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode items = objectMapper.readTree(result.getResponse().getContentAsString()).get("data");

        assertEquals(24, items.size(), "时段分布必须固定 24 项");
        double sumPercent = 0;
        int sumCount = 0;
        for (int hour = 0; hour < 24; hour++) {
            JsonNode item = items.get(hour);
            assertEquals(hour, item.get("hour").asInt(), "第 " + hour + " 项的小时值必须等于下标（必须补 0，不能跳过）");
            assertEquals(String.format("%02d:00", hour), item.get("label").asText());
            assertTrue(item.get("orderCount").asInt() >= 0);
            sumPercent += item.get("percent").asDouble();
            sumCount += item.get("orderCount").asInt();
        }
        assertTrue(sumCount >= 1, "今天应至少有 1 单被统计到");
        if (sumCount > 0) {
            assertTrue(Math.abs(sumPercent - 100) < 0.5,
                    "24 项占比合计应约等于 100，实际 " + sumPercent);
        }
    }

    // ---------------- 4. 分类销售排序 ----------------

    @Test
    @DisplayName("分类销售：按金额倒序、字段齐全、占比合计约 100")
    void categorySalesShouldBeSortedByAmount() throws Exception {
        paidOrder();
        MvcResult result = mockMvc.perform(withToken(get("/api/shop/finance/category"), shopToken)
                        .param("from", LocalDate.now().minusDays(30).toString())
                        .param("to", LocalDate.now().toString()))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode items = objectMapper.readTree(result.getResponse().getContentAsString()).get("data");

        assertTrue(items.size() >= 1, "近 30 天应有分类销售数据（demo 数据里有订单）");
        BigDecimal prevAmount = null;
        double sumPercent = 0;
        for (JsonNode item : items) {
            assertFalse(item.get("categoryName").asText().isEmpty(), "分类名不能为空");
            assertTrue(item.get("quantity").asInt() > 0, "份数应大于 0");
            BigDecimal amount = item.get("amount").decimalValue();
            assertTrue(amount.compareTo(BigDecimal.ZERO) > 0, "金额应大于 0");
            if (prevAmount != null) {
                assertTrue(prevAmount.compareTo(amount) >= 0,
                        "必须按金额倒序：前一 " + prevAmount + " 当前 " + amount);
            }
            prevAmount = amount;
            sumPercent += item.get("percent").asDouble();
        }
        assertTrue(Math.abs(sumPercent - 100) < 1.0, "分类占比合计应约等于 100，实际 " + sumPercent);
    }

    // ---------------- 5. 复购率计算 ----------------

    @Test
    @DisplayName("复购率：同一顾客在本区间下 2 单即算复购，新客 = 区间前无成交的人")
    void retentionShouldBeComputedFromSameSnapshot() throws Exception {
        // 顾客 A（13800138000）在区间内下 2 单 → 复购
        paidOrder();
        paidOrder();

        // 顾客 B 是全新手机号 → 区间前没有订单 → 新客。
        // 注意新顾客必须先建收货地址，否则下单直接 404「还没有收货地址」——
        // 这一步不能省，它同时验证了"新客"这条链路的真实性。
        // 用一个**本次运行唯一**的手机号：固定手机号在第二次跑时会变成老客，
        // 那时 newCustomers 断言会假红（测试应该是可重复的）。
        // 手机号必须唯一到「每次运行都不同」。
        // 原来用 currentTimeMillis()/1000（秒级），同一秒内跑两次就会撞号 ——
        // 撞号的后果是登录进了上一个用户的账户，那个用户今天已经下过单，
        // 于是 newCustomers=0，断言假红。
        // 用纳秒末 8 位 + 随机数，冲突概率可以忽略。
        // 真随机 + 查重（同 freshCustomerShouldBeCountedAsNew 的理由）
        String freshPhone = null;
        for (int attempt = 0; attempt < 20; attempt++) {
            String candidate = "136" + String.format("%08d",
                    java.util.concurrent.ThreadLocalRandom.current().nextInt(100000000));
            Integer exists = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM user WHERE phone = ?", Integer.class, candidate);
            if (exists == null || exists == 0) {
                freshPhone = candidate;
                break;
            }
        }
        assertNotNull(freshPhone, "拿不到未被占用的手机号");
        String freshToken = login("/api/user/auth/login",
                "{\"phone\":\"" + freshPhone + "\",\"code\":\"1234\"}");
        tempUserIds.add(jdbcTemplate.queryForObject(
                "SELECT id FROM user WHERE phone = ?", Long.class, freshPhone));
        mockMvc.perform(withToken(post("/api/user/address"), freshToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"consignee\":\"新客\",\"phone\":\"" + freshPhone + "\","
                                + "\"province\":\"广东省\",\"city\":\"深圳市\",\"district\":\"南山区\","
                                + "\"detail\":\"复购用例地址 1 号\",\"label\":\"公司\",\"isDefault\":1}"))
                .andExpect(jsonPath("$.code").value(200));
        paidOrderAs(freshToken);

        LocalDate from = LocalDate.now();
        MvcResult result = mockMvc.perform(withToken(get("/api/shop/finance/retention"), shopToken)
                        .param("from", from.toString())
                        .param("to", LocalDate.now().toString()))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode data = objectMapper.readTree(result.getResponse().getContentAsString()).get("data");

        int total = data.get("totalCustomers").asInt();
        int repeat = data.get("repeatCustomers").asInt();
        int newCustomers = data.get("newCustomers").asInt();

        // ---- 断言策略：验「口径自洽」而不是「具体人数」 ----
        //
        // 为什么不断言 newCustomers >= 1：
        // 这个库是全量测试共用的，跑过几轮之后今天已经有若干历史测试用户下过单。
        // 再新造一个用户，「今天下过单的人」里既有新客也有老客，
        // 具体几个新客取决于之前跑过什么 —— 把数字写进断言就是让测试依赖执行顺序。
        //
        // 真正要守的是复购报表的口径：
        //   1. 今天的下单人数 >= 2（A 和 B 都在）
        //   2. A 今天下了 2 单，所以复购人数 >= 1
        //   3. 新客 <= 下单人数，且 老客 + 新客 == 下单人数（同一快照，不能自相矛盾）
        //   4. 复购率 == 复购人数 / 下单人数（精度 2 位）
        assertTrue(total >= 2, "今天至少应有 2 个下单顾客（A 与 B），实际 " + total);
        assertTrue(repeat >= 1, "A 今天下了 2 单，应计入复购，实际 repeatCustomers=" + repeat);
        assertTrue(newCustomers >= 0, "新客数不能为负");
        assertTrue(newCustomers <= total, "新客数不能超过下单人数（同一快照内计算）");
        assertEquals(total - newCustomers, data.get("returningCustomers").asInt(),
                "老客应等于 下单人数 - 新客");

        // 复购率 = 复购人数 / 下单人数，两位小数
        BigDecimal expectedRate = BigDecimal.valueOf(repeat).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(total), 2, java.math.RoundingMode.HALF_UP);
        assertEquals(0, expectedRate.compareTo(data.get("repeatRate").decimalValue()),
                "复购率应为 " + expectedRate + "%，实际 " + data.get("repeatRate").decimalValue());
    }

    /**
     * 新客判定：单独用「今天」这一格数据验，不依赖库里的历史。
     *
     * <p><b>为什么要单独一个用例</b>：上面的复购用例因为共用数据库，
     * 无法稳定断言「新客至少 1 人」—— 之前的测试跑过之后今天就已有人下过单。
     * 但「新客判定」是复购报表的核心口径（它决定了「这个月拉新有没有效」），
     * 不能不验。
     *
     * <p><b>怎么做到不依赖历史</b>：造一个手机号，先查它在区间前有没有单
     * （全新手机号必然没有），下单后再查报表，此时
     * 「今天的下单人数」里一定有它，且它一定被算进新客。
     * 断言的是「这个人在新客名单里」，而不是「新客总数正好是几」。
     */
    @Test
    @DisplayName("新客判定：区间前无单的用户，下单后被算进新客（不依赖库里的历史数据）")
    void freshCustomerShouldBeCountedAsNew() throws Exception {
        // 手机号必须真随机且查重：
        // 用 nanoTime/1000 仍可能在同一秒内重复（除以 1000 就丢了精度），
        // 撞号的后果是登进了别人账户 —— 那个人可能今天之前就下过单，
        // 于是「全新用户」的前提不成立，断言假红。
        String phone = null;
        for (int attempt = 0; attempt < 20; attempt++) {
            String candidate = "136" + String.format("%08d",
                    java.util.concurrent.ThreadLocalRandom.current().nextInt(100000000));
            Integer exists = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM user WHERE phone = ?", Integer.class, candidate);
            if (exists == null || exists == 0) {
                phone = candidate;
                break;
            }
        }
        assertNotNull(phone, "20 次随机都没拿到未被占用的手机号，检查库里是否残留大量测试用户");
        String token = login("/api/user/auth/login",
                "{\"phone\":\"" + phone + "\",\"code\":\"1234\"}");

        long userId = jdbcTemplate.queryForObject(
                "SELECT id FROM user WHERE phone = ?", Long.class, phone);
        assertNotNull(userId, "登录应自动注册新用户");
        tempUserIds.add(userId);   // @AfterEach 负责清理，断言失败也不留脏数据

        mockMvc.perform(withToken(post("/api/user/address"), token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"consignee\":\"新客\",\"phone\":\"" + phone + "\","
                                + "\"province\":\"广东省\",\"city\":\"深圳市\",\"district\":\"南山区\","
                                + "\"detail\":\"新客用例地址\",\"label\":\"公司\",\"isDefault\":1}"))
                .andExpect(jsonPath("$.code").value(200));
        paidOrderAs(token);

        // 直接查库确认：这个用户今天有已支付单，且今天之前一单都没有
        Integer before = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM orders WHERE user_id = ? AND status IN (2,3,4,5) "
                        + "AND DATE(order_time) < CURDATE()", Integer.class, userId);
        Integer today = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM orders WHERE user_id = ? AND status IN (2,3,4,5) "
                        + "AND DATE(order_time) = CURDATE()", Integer.class, userId);
        // 诊断信息：失败时把 phone / userId / 该用户全部订单打出来，
        // 否则只知道「之前有 N 单」，不知道是谁的、哪一单
        assertEquals(0, before == null ? -1 : before.intValue(),
                "全新手机号在区间前不该有单。phone=" + phone + " userId=" + userId
                        + " 订单=" + jdbcTemplate.queryForList(
                                "SELECT id,status,DATE(order_time) FROM orders WHERE user_id = ?",
                                userId));
        assertTrue(today != null && today > 0, "刚下的单应已支付并计入今天");

        // 报表侧：这个用户必须被算进新客
        LocalDate today0 = LocalDate.now();
        MvcResult result = mockMvc.perform(withToken(get("/api/shop/finance/retention"), shopToken)
                        .param("from", today0.toString())
                        .param("to", today0.toString()))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode data = objectMapper.readTree(result.getResponse().getContentAsString()).get("data");

        int total = data.get("totalCustomers").asInt();
        int newCustomers = data.get("newCustomers").asInt();
        // 库里有历史测试用户，所以不能断言 newCustomers == 1；
        // 但可以断言「新客至少 1 人」（就是刚造的这位）且口径自洽
        assertTrue(newCustomers >= 1,
                "刚造的全新用户应计入新客，实际 newCustomers=" + newCustomers);
        assertTrue(newCustomers <= total, "新客不能超过下单人数");
        assertEquals(total - newCustomers, data.get("returningCustomers").asInt(),
                "老客应等于 下单人数 - 新客");

        // 清理由 @AfterEach 统一做（断言失败时也会执行）
    }

    // ---------------- 6. CSV 导出含表头 ----------------

    @Test
    @DisplayName("CSV 导出：表头齐全、每天一行 + 合计行、Content-Type 触发下载")
    void exportCsvShouldContainHeaderAndRows() throws Exception {
        paidOrder();
        LocalDate from = LocalDate.now().minusDays(2);
        LocalDate to = LocalDate.now();

        MvcResult result = mockMvc.perform(withToken(get("/api/shop/finance/export"), shopToken)
                        .param("from", from.toString())
                        .param("to", to.toString()))
                .andExpect(header().string("Content-Disposition",
                        containsString("attachment")))
                .andExpect(header().string("Content-Type",
                        containsString("text/csv")))
                .andReturn();

        // UTF-8 BOM 去掉后再比对内容（BOM 是给 Excel 的兼容，不是数据）
        String csv = result.getResponse().getContentAsString().replace("\uFEFF", "");
        String[] lines = csv.split("\n");
        assertEquals("日期,订单数,收款,退款,净收入,客单价", lines[0].trim(), "表头必须完全一致（顺序也固定）");
        // 3 天 + 1 行合计 = 4 行（另有末尾换行）
        assertTrue(lines.length >= 4, "3 天区间应有 表头 + 3 行 + 合计，实际行数 " + lines.length);

        // 每一行的列数都必须是 6
        for (String line : lines) {
            if (line.trim().isEmpty()) {
                continue;
            }
            assertEquals(6, line.split(",", -1).length, "每行必须是 6 列：" + line);
        }
        // 合计行
        String lastLine = lines[lines.length - 1].trim();
        assertTrue(lastLine.startsWith("合计,"), "最后一行应为合计行，实际 " + lastLine);

        // 日期列递增，而且覆盖到区间首日
        assertTrue(lines[1].trim().startsWith(from.toString()), "第一行数据应为区间首日 " + from);

        // Service 层直调，确认返回 String 而不是流（可被单测断言）
        String direct = financeReportService.exportCsv(from, to);
        assertTrue(direct.startsWith("日期,订单数,收款,退款,净收入,客单价"), "Service 直出也应带表头");
    }

    // ---------------- 附加：后台只读报表 + 跨端隔离 ----------------

    @Test
    @DisplayName("后台报表与商家端同口径；商家令牌打后台接口必须 401")
    void adminReportsShareCaliberAndRejectShopToken() throws Exception {
        paidOrder();
        String range = "?from=" + LocalDate.now().minusDays(6) + "&to=" + LocalDate.now();

        MvcResult shopSide = mockMvc.perform(withToken(get("/api/shop/finance/revenue" + range), shopToken))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        MvcResult adminSide = mockMvc.perform(withToken(get("/api/admin/finance/revenue" + range), adminToken))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode shopData = objectMapper.readTree(shopSide.getResponse().getContentAsString()).get("data");
        JsonNode adminData = objectMapper.readTree(adminSide.getResponse().getContentAsString()).get("data");

        assertEquals(0, shopData.get("netAmount").decimalValue()
                        .compareTo(adminData.get("netAmount").decimalValue()),
                "两端净收入必须一致（同一个 Service，同一套口径）");
        assertEquals(shopData.get("paidCount").asInt(), adminData.get("paidCount").asInt(),
                "两端支付笔数必须一致");

        // 环比对照区间是等长的上一段
        assertEquals(LocalDate.now().minusDays(7).toString(), adminData.get("compareTo").asText(),
                "对照区间应紧邻本区间之前");

        // 跨端隔离：商家令牌不能调后台接口
        mockMvc.perform(withToken(get("/api/admin/finance/dashboard"), shopToken))
                .andExpect(status().isUnauthorized());
    }

    // ---------------- 附加：参数校验 ----------------

    @Test
    @DisplayName("日期格式错误返回 400 与可读提示，不是 500")
    void invalidDateShouldReturn400() throws Exception {
        mockMvc.perform(withToken(get("/api/shop/finance/revenue"), shopToken)
                        .param("from", "2026/01/01")
                        .param("to", "2026-01-31"))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.msg").value(containsString("不是一个有效日期")));

        // from 晚于 to：跨字段校验
        mockMvc.perform(withToken(get("/api/shop/finance/revenue"), shopToken)
                        .param("from", "2026-02-01")
                        .param("to", "2026-01-01"))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.msg").value(containsString("晚于")));
    }

    // ---------------- 附加：菜品排行 ----------------

    @Test
    @DisplayName("菜品排行：只排单品、按份数倒序、条数不超过 limit、并列时顺序稳定")
    void dishRankingShouldBeStableAndBounded() throws Exception {
        paidOrder();
        String range = "?from=" + LocalDate.now().minusDays(30) + "&to=" + LocalDate.now();

        MvcResult first = mockMvc.perform(withToken(get("/api/shop/finance/dish-ranking" + range + "&limit=5"),
                        shopToken))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        MvcResult second = mockMvc.perform(withToken(get("/api/shop/finance/dish-ranking" + range + "&limit=5"),
                        shopToken))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();

        JsonNode items = objectMapper.readTree(first.getResponse().getContentAsString()).get("data");
        assertTrue(items.size() <= 5, "条数不能超过 limit，实际 " + items.size());
        assertTrue(items.size() >= 1, "近 30 天应有销量数据");

        int prevQty = Integer.MAX_VALUE;
        for (JsonNode item : items) {
            assertTrue(item.get("dishId").asLong() > 0, "菜品榜必须只含单品（dishId 非空）");
            assertTrue(item.get("quantity").asInt() > 0);
            assertTrue(item.get("quantity").asInt() <= prevQty, "必须按份数倒序");
            prevQty = item.get("quantity").asInt();
        }
        assertEquals(first.getResponse().getContentAsString().contains("\"dishId\""),
                second.getResponse().getContentAsString().contains("\"dishId\""),
                "两次请求形状一致");
        assertEquals(items.get(0).get("dishId").asLong(),
                objectMapper.readTree(second.getResponse().getContentAsString())
                        .get("data").get(0).get("dishId").asLong(),
                "同一份数据两次请求第一名必须相同（并列时有稳定的第二排序键）");
    }

    // ---------------- 附加：支付方式与退款原因 ----------------

    @Test
    @DisplayName("支付方式分布与退款原因 TOP：字段齐全、比例合计约 100、空原因不丢失")
    void paymentAndRefundReasonsShouldBeComplete() throws Exception {
        long orderId = paidOrder();
        // 造一笔退款，保证退款原因有数据
        mockMvc.perform(withToken(post("/api/shop/finance/refund"), shopToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + orderId + ",\"reason\":\"报表用例-菜凉了\"}"))
                .andExpect(jsonPath("$.code").value(200));

        String range = "?from=" + LocalDate.now().minusDays(30) + "&to=" + LocalDate.now();

        JsonNode payments = objectMapper.readTree(mockMvc.perform(
                        withToken(get("/api/shop/finance/payment-methods" + range), shopToken))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn().getResponse().getContentAsString()).get("data");
        assertTrue(payments.size() >= 1, "应有支付方式数据");
        double sumPercent = 0;
        for (JsonNode item : payments) {
            assertFalse(item.get("payMethodText").asText().isEmpty(), "支付方式必须有中文名");
            assertTrue(item.get("orderCount").asInt() > 0);
            assertTrue(item.get("amount").decimalValue().compareTo(BigDecimal.ZERO) > 0);
            sumPercent += item.get("percent").asDouble();
        }
        assertTrue(Math.abs(sumPercent - 100) < 1.0, "支付方式占比合计应约等于 100，实际 " + sumPercent);

        JsonNode reasons = objectMapper.readTree(mockMvc.perform(
                        withToken(get("/api/shop/finance/refund-reasons" + range), shopToken))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn().getResponse().getContentAsString()).get("data");
        assertTrue(reasons.size() >= 1, "应有退款原因数据");
        boolean foundOurReason = false;
        for (JsonNode item : reasons) {
            assertFalse(item.get("reason").asText().isEmpty(), "原因不能为空（空原因归到「未填写」）");
            assertTrue(item.get("refundCount").asInt() > 0);
            if ("报表用例-菜凉了".equals(item.get("reason").asText())) {
                foundOurReason = true;
            }
        }
        assertTrue(foundOurReason, "刚造退款的原因应出现在 TOP 里（按原话分组，不归类）");

        // 星期规律固定 7 项
        JsonNode weekdays = objectMapper.readTree(mockMvc.perform(
                        withToken(get("/api/shop/finance/weekday" + range), shopToken))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn().getResponse().getContentAsString()).get("data");
        assertEquals(7, weekdays.size(), "星期规律必须固定 7 项");
        for (int i = 0; i < 7; i++) {
            assertEquals(i + 1, weekdays.get(i).get("weekday").asInt(), "星期序号必须 1..7 连续");
            assertFalse(weekdays.get(i).get("weekdayText").asText().isEmpty());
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

    private JsonNode dashboard() throws Exception {
        MvcResult result = mockMvc.perform(withToken(get("/api/shop/finance/dashboard"), shopToken))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("data");
    }

    private long paidOrder() throws Exception {
        return paidOrderAs(userToken);
    }

    /** 用指定顾客令牌下一笔已支付订单。 */
    private long paidOrderAs(String token) throws Exception {
        // 幂等键必须全局唯一。
        // 原来用 seq（每方法重置 + 毫秒级种子），不同方法之间会撞出同一个键 ——
        // 撞了之后 submit 走「幂等命中」返回旧订单，于是「新客下的那一单」
        // 其实挂在了别的用户名下，newCustomers 断言就假红。
        String key = "fin-" + System.nanoTime() + "-" + (++seq);
        MvcResult sub = mockMvc.perform(withToken(post("/api/user/order/submit"), token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[{\"dishId\":1,\"number\":1}],\"idempotencyKey\":\"" + key + "\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        long orderId = objectMapper.readTree(sub.getResponse().getContentAsString())
                .get("data").get("orderId").asLong();
        mockMvc.perform(withToken(post("/api/user/order/" + orderId + "/pay"), token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"payMethod\":1}"))
                .andExpect(jsonPath("$.code").value(200));
        return orderId;
    }

    private BigDecimal paidAmount(long orderId) {
        List<BigDecimal> list = jdbcTemplate.queryForList(
                "SELECT amount FROM payment_record WHERE order_id = ? AND status = 1",
                BigDecimal.class, orderId);
        return list.isEmpty() ? BigDecimal.ZERO : list.get(0);
    }
}
