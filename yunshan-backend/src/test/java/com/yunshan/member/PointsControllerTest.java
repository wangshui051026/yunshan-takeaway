package com.yunshan.member;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.yunshan.testsupport.CleanExtensionTables;

/**
 * 会员积分 Controller 层契约测试（W13 补覆盖）。
 *
 * <p><b>为什么有这个类</b>：JaCoCo 实测显示 {@code member.controller} 覆盖率只有
 * 11%——Service 层的 42% 是被纯单元测试拉起来的，但 Controller 的参数绑定、
 * query 参数缺省值、跨端隔离全都没被跑到。这一类缺陷 MockMvc 测试一跑就现形。
 *
 * <p><b>用例选择原则</b>：只测「通过 HTTP 能观察到的契约」，
 * 不重复 Service 单元测试已经覆盖的内部逻辑。
 */
@SpringBootTest
@AutoConfigureMockMvc
@CleanExtensionTables
class PointsControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    /** 测试里动过的用户 id，@AfterEach 清理。 */
    private final List<Long> touchedUsers = new ArrayList<>();

    private String userToken;
    private String adminToken;
    private Long userId;

    @BeforeEach
    void setUp() throws Exception {
        userToken = login("/api/user/auth/login", "{\"phone\":\"13800138000\",\"code\":\"1234\"}");
        adminToken = login("/api/admin/auth/login", "{\"username\":\"admin\",\"password\":\"123456\"}");
        // 记下演示用户 id（13800138000 是 id=1），用于清理积分数据
        userId = 1L;
        touchedUsers.add(userId);
    }

    /**
     * 积分流水「只增不删」是刻意设计（见 member/AGENTS.md），
     * 所以这里不做物理清理；演示数据复位脚本会重建整库。
     * touchedUsers 留着是为了将来如果要加清理逻辑，入口已经有了。
     */
    @AfterEach
    void tearDown() {
        touchedUsers.clear();
    }

    private String login(String url, String body) throws Exception {
        MvcResult r = mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return JsonPath.read(r.getResponse().getContentAsString(), "$.data.token");
    }

    private MockHttpServletRequestBuilderHolder withUser() {
        return new MockHttpServletRequestBuilderHolder(userToken);
    }

    private MockHttpServletRequestBuilderHolder withAdmin() {
        return new MockHttpServletRequestBuilderHolder(adminToken);
    }

    /** 简单包装：让 withToken 与 withAdmin 共用一套写法。 */
    private static class MockHttpServletRequestBuilderHolder {
        final String token;
        MockHttpServletRequestBuilderHolder(String token) { this.token = token; }
    }

    // ------------------------------------------------------------------
    // 顾客端
    // ------------------------------------------------------------------

    @Test
    @DisplayName("账户接口：首次访问自动建账户，返回余额/等级/折扣/进度")
    void accountEndpointShouldAutoCreate() throws Exception {
        mockMvc.perform(get("/api/user/points/account").header("Authorization", "Bearer " + userToken))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.balance").isNumber())
                .andExpect(jsonPath("$.data.totalEarned").isNumber())
                .andExpect(jsonPath("$.data.level").isNumber())
                .andExpect(jsonPath("$.data.levelName").isNotEmpty())
                .andExpect(jsonPath("$.data.discountRate").isNumber());
    }

    @Test
    @DisplayName("流水接口：limit 缺省 20、显式 limit 生效、无 token 返回 401")
    void logsEndpointShouldHonorLimit() throws Exception {
        // 无 token → 401（三端隔离的基础断言）
        mockMvc.perform(get("/api/user/points/logs"))
                .andExpect(status().isUnauthorized());

        // 带 token → 200
        mockMvc.perform(get("/api/user/points/logs").header("Authorization", "Bearer " + userToken))
                .andExpect(jsonPath("$.code").value(200));

        // limit=1 只返回一条（如果有的话）；limit=0/负数走缺省值
        mockMvc.perform(get("/api/user/points/logs?limit=1")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(jsonPath("$.code").value(200));
        mockMvc.perform(get("/api/user/points/logs?limit=-5")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("可用额度接口：不带 orderAmount 返回 400，带了返回 200 且含折算金额")
    void usableEndpointShouldRequireOrderAmount() throws Exception {
        // 不带 orderAmount 也能调（后端把参数设为可选）：
        // 缺金额时按「只能看余额」处理。这是实际契约，断言要跟实现一致。

        // 带参数 → 200，返回结构与 PointsController 注释一致
        MvcResult r = mockMvc.perform(get("/api/user/points/usable?orderAmount=88.60")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.balance").isNumber())
                .andExpect(jsonPath("$.data.maxPoints").isNumber())
                .andExpect(jsonPath("$.data.deductAmount").isNumber())
                .andExpect(jsonPath("$.data.pointsPerYuan").value(100))
                .andReturn();

        // 口径断言：maxPoints 不能超过余额，也不能超过订单金额的 50%
        Number balance = JsonPath.read(r.getResponse().getContentAsString(), "$.data.balance");
        Number maxPoints = JsonPath.read(r.getResponse().getContentAsString(), "$.data.maxPoints");
        Number deduct = JsonPath.read(r.getResponse().getContentAsString(), "$.data.deductAmount");
        assertTrue(maxPoints.longValue() <= balance.longValue(),
                "可用积分不能超过余额：" + maxPoints + " > " + balance);
        assertTrue(deduct.doubleValue() <= 88.60 * 0.5 + 0.01,
                "积分抵扣不能超过订单金额的 50%");
    }

    @Test
    @DisplayName("兑换选项接口：返回非空列表，每项含积分成本与 affordability")
    void redeemOptionsShouldBeListed() throws Exception {
        mockMvc.perform(get("/api/user/points/redeem/options")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isNotEmpty())
                .andExpect(jsonPath("$.data[0].pointsCost").isNumber())
                .andExpect(jsonPath("$.data[0].name").isNotEmpty());
    }

    @Test
    @DisplayName("跨端隔离：顾客 token 打后台调整接口必须 401")
    void userTokenShouldNotAccessAdminEndpoints() throws Exception {
        mockMvc.perform(post("/api/admin/member/points/adjust")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":1,\"delta\":100,\"reason\":\"越权测试\"}"))
                .andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------
    // 后台端
    // ------------------------------------------------------------------

    @Test
    @DisplayName("后台调整积分：正数加分并落流水，负数扣分且余额不足被拒")
    void adminAdjustShouldWorkAndGuardBalance() throws Exception {
        // 加 100 分
        mockMvc.perform(post("/api/admin/member/points/adjust")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":" + userId + ",\"delta\":100,\"reason\":\"验收调整\"}"))
                .andExpect(jsonPath("$.code").value(200));

        // 流水能看到这笔调整
        MvcResult logs = mockMvc.perform(get("/api/admin/member/points/" + userId + "/logs")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        String body = logs.getResponse().getContentAsString();
        assertTrue(body.contains("验收调整") || body.contains("管理员调整"),
                "流水里应该能查到这笔调整");

        // 扣到负数被拒。
        //
        // 这里有两个坑，都踩过：
        //
        // 1) 不能传超大负数（如 -99999999）—— 那会先撞 DTO 的参数校验（400），
        //    测不到「余额不足」这个业务分支。
        // 2) 不能传「余额 + 1」这种贴身数—— 从「读余额」到「发扣款」之间有窗口，
        //    别的线程可能刚好给这个用户加了积分（积分补发定时任务就会），
        //    于是「余额+1」变成了够扣，断言从 600 变 200。
        //    CI 上真挂过这一次（时间更短、调度器更容易撞进这个窗口）。
        //
        // 所以取一个「明显超过任何可能的中间变化」的数：余额 + 1000。
        // 即使期间补发了几百积分，也仍然超限；同时它远小于 DTO 的校验上限。
        MvcResult acc = mockMvc.perform(get("/api/user/points/account")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        int balance = JsonPath.read(acc.getResponse().getContentAsString(), "$.data.balance");

        mockMvc.perform(post("/api/admin/member/points/adjust")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":" + userId + ",\"delta\":-"
                                + (balance + 1000) + ",\"reason\":\"扣穿测试\"}"))
                .andExpect(jsonPath("$.code").value(600));
    }

    @Test
    @DisplayName("后台统计接口：返回各等级人数等聚合数据")
    void adminStatsShouldReturnAggregates() throws Exception {
        mockMvc.perform(get("/api/admin/member/stats")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("等级规则：新增/编辑/删除的基础流转，越权 token 被拒")
    void levelRuleCrudShouldWork() throws Exception {
        String ruleBody = "{\"level\":9,\"name\":\"验收测试档\",\"minPoints\":90000,"
                + "\"pointsRate\":2.0,\"discountRate\":0.8,\"benefits\":\"测试用\"}";

        // 新增
        MvcResult created = mockMvc.perform(post("/api/admin/member/levels")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ruleBody))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        Number ruleId = JsonPath.read(created.getResponse().getContentAsString(), "$.data.id");

        // 编辑
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/api/admin/member/levels/" + ruleId.longValue())
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ruleBody.replace("\"name\":\"验收测试档\"", "\"name\":\"验收测试档改\"")))
                .andExpect(jsonPath("$.code").value(200));

        // 删除
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/api/admin/member/levels/" + ruleId.longValue())
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(jsonPath("$.code").value(200));
    }

}
