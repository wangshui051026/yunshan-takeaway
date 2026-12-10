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

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * 预约单（W12 预约模块）。
 *
 * <p>七条用例覆盖 create 的五条拒绝路径 + 取消 + 确认/完成流转，
 * 对应 ReservationService 里「六条硬规则」的前四条与状态机。
 *
 * <p>为什么要<b>动态挑时段</b>而不是写死 12:00：本类是集成测试，跑的时候可能是
 * 上午 10 点也可能是晚上 21 点。「今天 12:00」在 21 点跑就会命中「时段已过」，
 * 于是「创建成功」用例在下午之后必然变红 —— 这是最典型的「测试自己有时区 bug」。
 * 所以这里先算出一个「今天还没过」的时段；一个都没有就改用明天。
 */
@SpringBootTest
@AutoConfigureMockMvc
@com.yunshan.testsupport.CleanExtensionTables
class ReservationTest {

    private static final String USER_PHONE = "13800138000";
    private static final String SHOP_USER = "{\"username\":\"shop01\",\"password\":\"123456\"}";
    private static final String USER_LOGIN = "{\"phone\":\"" + USER_PHONE + "\",\"code\":\"1234\"}";

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private org.springframework.context.ApplicationContext applicationContext;

    // ---------------------------------------------------------------
    // 创建成功
    // ---------------------------------------------------------------

    @Test
    @DisplayName("创建预约成功：单号 YY 开头、状态 1、金额按 DB 单价重算、明细落 JSON 快照")
    void createShouldSucceed() throws Exception {
        String token = loginUser();
        String[] slot = futureSlot();

        // 宫保鸡丁 28.00 × 2 = 56.00（不用前端传任何金额）
        String body = reservationJson(slot[0], slot[1],
                "[{\"dishId\":1,\"number\":2}]", "少放辣");

        MvcResult result = mockMvc.perform(auth(post("/api/user/reservation"), token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.msg").value("预约成功，商家确认后会通知你"))
                .andExpect(jsonPath("$.data.status").value(1))
                .andExpect(jsonPath("$.data.statusText").value("待确认"))
                .andExpect(jsonPath("$.data.reserveTime").value(slot[1]))
                .andExpect(jsonPath("$.data.pickupTypeText").value("到店自取"))
                .andExpect(jsonPath("$.data.items[0].name").value("宫保鸡丁"))
                .andExpect(jsonPath("$.data.items[0].number").value(2))
                // 金额断言是关键：说明后端自己算出了 56.00，而不是抄了别处
                .andExpect(jsonPath("$.data.amount").value(56.00))
                .andExpect(jsonPath("$.data.items[0].amount").value(56.00))
                .andReturn();

        JsonNode data = readData(result);
        String no = data.get("reservationNo").asText();
        assertTrue(no.startsWith("YY"), "单号应以 YY 开头，实际：" + no);
        assertEquals(2 + 8 + 4, no.length(), "单号 = YY + yyyyMMdd + 4 位随机，共 14 字符");

        // 副作用：我的预约里真的多了一条
        mockMvc.perform(auth(get("/api/user/reservation/list"), token))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data[0].reservationNo").value(no));
    }

    // ---------------------------------------------------------------
    // 五条拒绝路径
    // ---------------------------------------------------------------

    @Test
    @DisplayName("过去的日期被拒：提示已过去并给出可选范围")
    void pastDateShouldBeRejected() throws Exception {
        String token = loginUser();
        String body = reservationJson(LocalDate.now().minusDays(1).toString(), "12:00",
                "[{\"dishId\":1,\"number\":1}]", null);

        mockMvc.perform(auth(post("/api/user/reservation"), token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(jsonPath("$.code").value(600))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("已经过去了")));
    }

    @Test
    @DisplayName("超过未来 7 天被拒：第 8 天不可约，提示窗口上限")
    void beyondSevenDaysShouldBeRejected() throws Exception {
        String token = loginUser();
        LocalDate tooFar = LocalDate.now().plusDays(7);   // 窗口是 today..today+6
        String body = reservationJson(tooFar.toString(), "12:00",
                "[{\"dishId\":1,\"number\":1}]", null);

        mockMvc.perform(auth(post("/api/user/reservation"), token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(jsonPath("$.code").value(600))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("最多只能预约未来 7 天")));
    }

    @Test
    @DisplayName("非营业时段被拒：10:30 不在 11:00-13:30 / 17:00-20:30 内")
    void nonBusinessSlotShouldBeRejected() throws Exception {
        String token = loginUser();
        String body = reservationJson(LocalDate.now().plusDays(1).toString(), "10:30",
                "[{\"dishId\":1,\"number\":1}]", null);

        mockMvc.perform(auth(post("/api/user/reservation"), token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(jsonPath("$.code").value(600))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("不是可预约时段")))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("11:00")));
    }

    @Test
    @DisplayName("当天已过的时段被拒：11:20 约 11:00 会被拦下")
    void expiredSlotTodayShouldBeRejected() throws Exception {
        String[] expired = expiredSlotToday();
        org.junit.jupiter.api.Assumptions.assumeTrue(expired != null,
                "当前时间还没有已过的营业时段（例如凌晨），跳过这条");

        String token = loginUser();
        String body = reservationJson(LocalDate.now().toString(), expired[1],
                "[{\"dishId\":1,\"number\":1}]", null);

        mockMvc.perform(auth(post("/api/user/reservation"), token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(jsonPath("$.code").value(600))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("已经过了")));
    }

    @Test
    @DisplayName("时段已满被拒：占满 20 单后再约，提示已约满并推荐其他时段")
    void fullSlotShouldBeRejected() throws Exception {
        String token = loginUser();
        // 用专用时段（当天最后一个），避免把别的用例要用的时段占掉
        String[] slot = new String[]{LocalDate.now().toString(), reservedSlot()};

        int filled = fillSlot(slot[0], slot[1], 20);
        assertEquals(20, filled, "前置条件：该时段应已被占满 20 单");

        String body = reservationJson(slot[0], slot[1], "[{\"dishId\":1,\"number\":1}]", null);
        mockMvc.perform(auth(post("/api/user/reservation"), token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(jsonPath("$.code").value(600))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("已约满")))
                // 不能只说「已约满」——必须给出还能选什么
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("换")));
    }

    // ---------------------------------------------------------------
    // 取消与流转
    // ---------------------------------------------------------------

    @Test
    @DisplayName("取消成功：1 → 4，且重复取消/完成后再取消都被拒并说明原因")
    void cancelShouldWorkThenBeRejected() throws Exception {
        String token = loginUser();
        String[] slot = futureSlot();
        long id = createReservation(token, slot[0], slot[1]);

        mockMvc.perform(auth(post("/api/user/reservation/" + id + "/cancel"), token))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.status").value(4))
                .andExpect(jsonPath("$.data.statusText").value("已取消"));

        // 副作用验证：列表里这条确实变成了已取消
        mockMvc.perform(auth(get("/api/user/reservation/list?status=4"), token))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data[0].id").value((int) id));

        mockMvc.perform(auth(post("/api/user/reservation/" + id + "/cancel"), token))
                .andExpect(jsonPath("$.code").value(600))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("已经取消过了")));
    }

    @Test
    @DisplayName("确认/完成流转：1 → 2 → 3，跳级与重复确认被拒")
    void confirmAndCompleteShouldFollowStateMachine() throws Exception {
        String token = loginUser();
        String shopToken = loginShop();
        String[] slot = futureSlot();
        long id = createReservation(token, slot[0], slot[1]);

        // 跳级：未确认直接完成 → 拒
        mockMvc.perform(auth(post("/api/shop/reservation/" + id + "/complete"), shopToken))
                .andExpect(jsonPath("$.code").value(600))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("只有「已确认」")));

        mockMvc.perform(auth(post("/api/shop/reservation/" + id + "/confirm"), shopToken))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.status").value(2))
                .andExpect(jsonPath("$.data.statusText").value("已确认"));

        // 重复确认 → 拒（CAS 影响 0 行）
        mockMvc.perform(auth(post("/api/shop/reservation/" + id + "/confirm"), shopToken))
                .andExpect(jsonPath("$.code").value(600))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("只有「待确认」")));

        mockMvc.perform(auth(post("/api/shop/reservation/" + id + "/complete"), shopToken))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.status").value(3))
                .andExpect(jsonPath("$.data.statusText").value("已完成"));

        // 已完成不能取消
        mockMvc.perform(auth(post("/api/user/reservation/" + id + "/cancel"), token))
                .andExpect(jsonPath("$.code").value(600))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("预约已完成")));
    }

    // ---------------------------------------------------------------
    // 辅助
    // ---------------------------------------------------------------

    private String loginUser() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/user/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content(USER_LOGIN))
                .andExpect(jsonPath("$.code").value(200)).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.token");
    }

    private String loginShop() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/shop/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content(SHOP_USER))
                .andExpect(jsonPath("$.code").value(200)).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.token");
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder builder, String token) {
        return builder.header("Authorization", "Bearer " + token);
    }

    private long createReservation(String token, String date, String time) throws Exception {
        String body = reservationJson(date, time,
                "[{\"dishId\":1,\"number\":1}]", null);
        MvcResult result = mockMvc.perform(auth(post("/api/user/reservation"), token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(jsonPath("$.code").value(200)).andReturn();
        return readData(result).get("id").asLong();
    }

    private String reservationJson(String date, String time, String items, String remark) {
        return "{\"consignee\":\"李小雨\",\"phone\":\"13800138000\","
                + "\"reserveDate\":\"" + date + "\","
                + "\"reserveTime\":\"" + time + "\","
                + "\"pickupType\":1,"
                + "\"items\":" + items + ","
                + "\"remark\":" + (remark == null ? "null" : "\"" + remark + "\"") + "}";
    }

    private JsonNode readData(MvcResult result) throws Exception {
        String body = result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        return objectMapper.readTree(body).get("data");
    }

    /**
     * 找一个今天还能约的时段；今天的全过了就用明天。
     *
     * <p><b>为什么要避开「17:00」这个专用时段</b>：{@link #timeSlotsShouldReflectOccupancy}
     * 和 {@link #fullSlotShouldBeRejected} 会往某个时段灌 20 单把它占满。
     * 如果其他用例也挑到同一个时段，就会莫名其妙收到「已约满」——
     * 这是集成测试里最常见的假失败来源（顺序依赖）。所以占满类用例统一用
     * 一个固定专用时段，其它用例从两端往里避开它。
     *
     * @return {@code [日期, 时段]}
     */
    private String[] futureSlot() {
        LocalDate today = LocalDate.now();
        LocalTime now = LocalTime.now();
        String reserved = reservedSlot();
        List<String> candidates = new ArrayList<>();
        for (String slot : allSlots()) {
            if (slot.equals(reserved)) {
                continue;
            }
            if (LocalTime.parse(slot, HH_MM).isAfter(now.plusMinutes(1))) {
                candidates.add(slot);
            }
        }
        // 从后往前挑：越靠后的时段越不容易被「当天已过」影响
        if (!candidates.isEmpty()) {
            return new String[]{today.toString(), candidates.get(candidates.size() - 1)};
        }
        // 今天的时段全过了 → 用明天，同样避开专用时段
        String slot = allSlots().get(0);
        for (String candidate : allSlots()) {
            if (!candidate.equals(reserved)) {
                slot = candidate;
                break;
            }
        }
        return new String[]{today.plusDays(1).toString(), slot};
    }

    /** 专门用来灌满的时段：取当天最后一个营业时段。 */
    private String reservedSlot() {
        return allSlots().get(allSlots().size() - 1);   // 20:30
    }

    /** 找一个今天已经过去的时段；凌晨时可能没有，返回 null 让用例 skip。 */
    private String[] expiredSlotToday() {
        LocalTime now = LocalTime.now();
        String last = null;
        for (String slot : allSlots()) {
            if (LocalTime.parse(slot, HH_MM).isBefore(now)) {
                last = slot;
            }
        }
        return last == null ? null : new String[]{LocalDate.now().toString(), last};
    }

    /** 与 ReservationService 的营业时段常量保持一致（测试里复制一份，防止常量被悄悄改掉）。 */
    private List<String> allSlots() {
        List<String> slots = new ArrayList<>();
        slots.add("11:00");
        slots.add("11:30");
        slots.add("12:00");
        slots.add("12:30");
        slots.add("13:00");
        slots.add("13:30");
        slots.add("17:00");
        slots.add("17:30");
        slots.add("18:00");
        slots.add("18:30");
        slots.add("19:00");
        slots.add("19:30");
        slots.add("20:00");
        slots.add("20:30");
        return slots;
    }

    /** 直接造 N 条有效预约把时段占满，避免 20 次 HTTP 往返。 */
    private int fillSlot(String date, String time, int count) {
        com.yunshan.engage.mapper.ReservationMapper mapper =
                applicationContext.getBean(com.yunshan.engage.mapper.ReservationMapper.class);
        Long userId = applicationContext.getBean(com.yunshan.user.mapper.UserMapper.class)
                .selectList(null).get(0).getId();
        int inserted = 0;
        for (int i = 0; i < count; i++) {
            com.yunshan.engage.entity.Reservation r = new com.yunshan.engage.entity.Reservation();
            r.setReservationNo("YYFILL" + System.nanoTime() + i);
            r.setUserId(userId);
            r.setConsignee("压测用户" + i);
            r.setPhone("1380013800" + (i % 10));
            r.setReserveDate(LocalDate.parse(date));
            r.setReserveTime(time);
            r.setPickupType(1);
            r.setAmount(java.math.BigDecimal.valueOf(10));
            r.setStatus(1);
            r.setItemsJson("[]");
            mapper.insert(r);
            inserted++;
        }
        return inserted;
    }

    /** 确认时段余量接口能正确反映「已满 / 已过」。 */
    @Test
    @DisplayName("可约时段接口：返回 14 个营业时段，已满的标记 full 且 remaining=0")
    void timeSlotsShouldReflectOccupancy() throws Exception {
        // 同样用专用时段，理由见 futureSlot 的注释
        String[] slot = new String[]{LocalDate.now().toString(), reservedSlot()};
        fillSlot(slot[0], slot[1], 20);

        MvcResult result = mockMvc.perform(auth(
                        get("/api/user/reservation/time-slots?date=" + slot[0]), loginUser()))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.length()").value(14))
                .andReturn();

        JsonNode slots = readData(result);
        JsonNode target = null;
        for (JsonNode node : slots) {
            if (slot[1].equals(node.get("time").asText())) {
                target = node;
                break;
            }
        }
        assertNotNull(target, "响应里应该包含时段 " + slot[1]);
        assertEquals(true, target.get("full").asBoolean(), "占满 20 单后 full 应为 true");
        assertEquals(0, target.get("remaining").asInt(), "占满后剩余应为 0");
        assertEquals(false, target.get("available").asBoolean(), "占满后不可约");
    }

    /**
     * 每个用例开始前清空预约表。
     *
     * <p>为什么需要：{@code fullSlotShouldBeRejected} 与 {@code timeSlotsShouldReflectOccupancy}
     * 会往「20:30」灌 20 单。如果不清，第二次跑（或另一个用例刚好挑到 20:30）
     * 就会收到莫名其妙的「已约满」，表现为随机失败。
     * 这是集成测试必备的隔离手段，与根规约里「测完清理」一致。
     */
    @org.junit.jupiter.api.BeforeEach
    void cleanReservations() {
        applicationContext.getBean(com.yunshan.engage.mapper.ReservationMapper.class)
                .delete(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper
                        <com.yunshan.engage.entity.Reservation>());
    }
}
