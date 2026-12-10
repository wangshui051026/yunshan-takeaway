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

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * 站内消息（W12）。
 *
 * <p>四条主干用例：发送、未读数、标记单条已读、全部已读。
 * 断言的重点不是「接口返回 200」，而是<b>未读数真的变了</b> ——
 * 这是小程序红点的唯一数据源，错了顾客会一直看到红点或永远看不到红点。
 *
 * <p>每个用例开始前清空该用户的消息：消息表没有唯一键，用例之间会互相累加，
 * 不清理的话「未读数=2」这种断言会在第二次跑时变成 4。
 */
@SpringBootTest
@AutoConfigureMockMvc
@com.yunshan.testsupport.CleanExtensionTables
class NotificationTest {

    private static final String USER_LOGIN = "{\"phone\":\"13800138000\",\"code\":\"1234\"}";
    private static final String ADMIN_LOGIN = "{\"username\":\"admin\",\"password\":\"123456\"}";
    private static final long USER_ID = 1L;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    // ---------------------------------------------------------------
    // 发送
    // ---------------------------------------------------------------

    @Test
    @DisplayName("后台发送通知：落到指定用户的消息列表，标题/内容/类型都对，初始未读")
    void adminSendShouldDeliverToUser() throws Exception {
        String userToken = loginUser();
        String adminToken = loginAdmin();
        clearAll(userToken);

        mockMvc.perform(auth(post("/api/admin/notification/send"), adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":" + USER_ID + ",\"type\":3,"
                                + "\"title\":\"系统维护通知\",\"content\":\"今晚 23:00 起维护 30 分钟\"}"))
                .andExpect(jsonPath("$.code").value(200))
                // 带上昵称，后台操作者能确认发给了谁
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("李小雨")));

        mockMvc.perform(auth(get("/api/user/notification/list"), userToken))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].title").value("系统维护通知"))
                .andExpect(jsonPath("$.data[0].content").value("今晚 23:00 起维护 30 分钟"))
                .andExpect(jsonPath("$.data[0].type").value(3))
                .andExpect(jsonPath("$.data[0].typeText").value("系统"))
                // 新消息必须是未读，否则红点永远不亮
                .andExpect(jsonPath("$.data[0].readFlag").value(false));
    }

    @Test
    @DisplayName("便捷方法：订单状态变更与领券通知的标题/类型/关联 id 正确")
    void convenienceMethodsShouldBuildProperMessages() throws Exception {
        String userToken = loginUser();
        clearAll(userToken);

        com.yunshan.engage.service.NotificationService service =
                applicationContext.getBean(com.yunshan.engage.service.NotificationService.class);

        com.yunshan.engage.entity.Notification order =
                service.notifyOrderStatus(USER_ID, 123L, "已送达");
        assertEquals("订单状态更新：已送达", order.getTitle());
        assertEquals(com.yunshan.engage.entity.Notification.TYPE_ORDER, order.getType().intValue());
        assertEquals(123L, order.getRelatedId().longValue());
        assertTrue(order.getContent().contains("已送达"), "正文应带上状态文案");

        com.yunshan.engage.entity.Notification coupon =
                service.notifyCoupon(USER_ID, "满 50 减 10");
        assertEquals("领券成功：满 50 减 10", coupon.getTitle());
        assertEquals(com.yunshan.engage.entity.Notification.TYPE_COUPON, coupon.getType().intValue());

        // 两条都真的落库了
        mockMvc.perform(auth(get("/api/user/notification/list"), userToken))
                .andExpect(jsonPath("$.data.length()").value(2));
    }

    // ---------------------------------------------------------------
    // 未读数
    // ---------------------------------------------------------------

    @Test
    @DisplayName("未读数：发送 3 条后为 3，标记 1 条已读后变 2")
    void unreadCountShouldTrackReadState() throws Exception {
        String userToken = loginUser();
        clearAll(userToken);

        mockMvc.perform(auth(get("/api/user/notification/unread-count"), userToken))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.count").value(0));

        sendMessages(3, "未读测试");

        mockMvc.perform(auth(get("/api/user/notification/unread-count"), userToken))
                .andExpect(jsonPath("$.data.count").value(3));

        long firstId = listIds(userToken).get(0);
        mockMvc.perform(auth(post("/api/user/notification/" + firstId + "/read"), userToken))
                .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(auth(get("/api/user/notification/unread-count"), userToken))
                .andExpect(jsonPath("$.data.count").value(2));
    }

    // ---------------------------------------------------------------
    // 标记已读
    // ---------------------------------------------------------------

    @Test
    @DisplayName("标记单条已读：该条 readFlag=true，重复标记仍 200（幂等）")
    void markReadShouldFlipFlag() throws Exception {
        String userToken = loginUser();
        clearAll(userToken);
        sendMessages(1, "单条已读测试");

        long id = listIds(userToken).get(0);

        mockMvc.perform(auth(post("/api/user/notification/" + id + "/read"), userToken))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.msg").value("已标记为已读"));

        // 副作用：列表里这条真的变成已读了
        mockMvc.perform(auth(get("/api/user/notification/list"), userToken))
                .andExpect(jsonPath("$.data[0].id").value((int) id))
                .andExpect(jsonPath("$.data[0].readFlag").value(true));

        // 重复标记：状态已达成，不报错
        mockMvc.perform(auth(post("/api/user/notification/" + id + "/read"), userToken))
                .andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("全部已读：一次清空全部未读，返回标记条数，未读数归零")
    void markAllReadShouldClearUnread() throws Exception {
        String userToken = loginUser();
        clearAll(userToken);
        sendMessages(4, "全部已读测试");

        mockMvc.perform(auth(get("/api/user/notification/unread-count"), userToken))
                .andExpect(jsonPath("$.data.count").value(4));

        mockMvc.perform(auth(post("/api/user/notification/read-all"), userToken))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").value(4))
                .andExpect(jsonPath("$.msg").value("已全部标记为已读"));

        mockMvc.perform(auth(get("/api/user/notification/unread-count"), userToken))
                .andExpect(jsonPath("$.data.count").value(0));

        // 再点一次：没有未读了，返回 0 条但仍成功
        mockMvc.perform(auth(post("/api/user/notification/read-all"), userToken))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").value(0))
                .andExpect(jsonPath("$.msg").value("没有未读消息"));
    }

    @Test
    @DisplayName("按类型筛选：只返回该类型的消息")
    void listShouldFilterByType() throws Exception {
        String userToken = loginUser();
        clearAll(userToken);

        com.yunshan.engage.service.NotificationService service =
                applicationContext.getBean(com.yunshan.engage.service.NotificationService.class);
        service.notifyOrderStatus(USER_ID, 1L, "已确认");
        service.notifyCoupon(USER_ID, "满 30 减 5");
        service.send(USER_ID, 3, "系统公告", "内容", null);

        mockMvc.perform(auth(get("/api/user/notification/list?type=1"), userToken))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].typeText").value("订单"));

        mockMvc.perform(auth(get("/api/user/notification/list?type=2"), userToken))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].typeText").value("优惠券"));
    }

    @Test
    @DisplayName("删除消息：再查列表少一条，重复删除返回 404 并说明原因")
    void deleteShouldRemoveMessage() throws Exception {
        String userToken = loginUser();
        clearAll(userToken);
        sendMessages(2, "删除测试");

        List<Long> ids = listIds(userToken);
        assertEquals(2, ids.size());

        mockMvc.perform(auth(post("/api/user/notification/" + ids.get(0) + "/delete"), userToken))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.msg").value("已删除"));

        mockMvc.perform(auth(get("/api/user/notification/list"), userToken))
                .andExpect(jsonPath("$.data.length()").value(1));

        mockMvc.perform(auth(post("/api/user/notification/" + ids.get(0) + "/delete"), userToken))
                .andExpect(jsonPath("$.code").value(404));
    }

    @Test
    @DisplayName("后台统计：总条数/未读/已读三项自洽")
    void adminStatsShouldBeConsistent() throws Exception {
        String userToken = loginUser();
        String adminToken = loginAdmin();
        clearAll(userToken);
        sendMessages(3, "统计测试");

        mockMvc.perform(auth(post("/api/user/notification/" + listIds(userToken).get(0) + "/read"),
                        userToken))
                .andExpect(jsonPath("$.code").value(200));

        MvcResult result = mockMvc.perform(auth(
                        get("/api/admin/notification/stats?userId=" + USER_ID), adminToken))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.total").value(3))
                .andExpect(jsonPath("$.data.unread").value(2))
                .andExpect(jsonPath("$.data.read").value(1))
                .andReturn();
        JsonNode data = readData(result);
        assertEquals(data.get("total").asLong(),
                data.get("unread").asLong() + data.get("read").asLong(),
                "总条数必须等于已读 + 未读");
    }

    // ---------------------------------------------------------------
    // 辅助
    // ---------------------------------------------------------------

    @Autowired
    private org.springframework.context.ApplicationContext applicationContext;

    private String loginUser() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/user/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content(USER_LOGIN))
                .andExpect(jsonPath("$.code").value(200)).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.token");
    }

    private String loginAdmin() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/admin/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content(ADMIN_LOGIN))
                .andExpect(jsonPath("$.code").value(200)).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.token");
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder builder, String token) {
        return builder.header("Authorization", "Bearer " + token);
    }

    private void sendMessages(int count, String titlePrefix) throws Exception {
        com.yunshan.engage.service.NotificationService service =
                applicationContext.getBean(com.yunshan.engage.service.NotificationService.class);
        for (int i = 0; i < count; i++) {
            service.send(USER_ID, 3, titlePrefix + i, "内容 " + i, null);
        }
    }

    /** 取当前列表里的全部消息 id，按接口返回顺序（新的在前）。 */
    private List<Long> listIds(String userToken) throws Exception {
        MvcResult result = mockMvc.perform(auth(get("/api/user/notification/list"), userToken))
                .andExpect(jsonPath("$.code").value(200)).andReturn();
        List<Long> ids = new ArrayList<>();
        for (JsonNode node : readData(result)) {
            ids.add(node.get("id").asLong());
        }
        return ids;
    }

    private JsonNode readData(MvcResult result) throws Exception {
        String body = result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        return objectMapper.readTree(body).get("data");
    }

    /**
     * 清空该用户全部消息。
     *
     * <p>消息表没有唯一键也没有软删列，用例之间会累加 ——
     * 不清的话「未读数=3」这类断言在第二次运行时必然失败。
     * 这里直接走删除接口，同时也在验证删除功能本身。
     */
    private void clearAll(String userToken) throws Exception {
        for (Long id : listIds(userToken)) {
            mockMvc.perform(auth(post("/api/user/notification/" + id + "/delete"), userToken));
        }
        mockMvc.perform(auth(get("/api/user/notification/unread-count"), userToken))
                .andExpect(jsonPath("$.data.count").value(0));
    }
}
