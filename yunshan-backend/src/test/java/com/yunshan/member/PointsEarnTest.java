package com.yunshan.member;

import com.jayway.jsonpath.JsonPath;import com.yunshan.member.entity.UserPoints;
import com.yunshan.member.entity.UserPointsLog;
import com.yunshan.member.mapper.UserPointsLogMapper;
import com.yunshan.member.mapper.UserPointsMapper;
import com.yunshan.member.service.MemberLevelService;
import com.yunshan.member.service.PointsService;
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

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * 积分发放（W12）：下单得分、重复发放幂等、0 元不发、等级倍率、退款扣回。
 *
 * <p>用<b>合成 userId</b>（99 亿号段）而不是演示数据里的 1/2 号用户：
 * {@code user_points} 对 {@code user} 没有外键，合成 id 完全够用，
 * 而且不会把 13800138000 的演示数据搞脏 —— 一旦搞脏，
 * 后续其他模块的断言会因为「李小雨莫名多了 88 分」而莫名其妙地红。
 *
 * <p>每个用例自己清场（{@code @BeforeEach} + {@code @AfterEach}），
 * 所以本类可以在任何顺序、反复执行。
 */
@SpringBootTest
@AutoConfigureMockMvc
@com.yunshan.testsupport.CleanExtensionTables
class PointsEarnTest {

    /** 合成用户号段：与演示数据的 1/2 号用户完全隔开。 */
    private static final long TEST_USER = 9_900_000_001L;
    /** 合成订单号段：真实订单 id 是自增小数字，撞不上。 */
    private static final long ORDER_A = 9_800_000_001L;
    private static final long ORDER_B = 9_800_000_002L;
    private static final long ORDER_C = 9_800_000_003L;

    @Autowired
    private PointsService pointsService;

    @Autowired
    private MemberLevelService memberLevelService;

    @Autowired
    private UserPointsMapper userPointsMapper;

    @Autowired
    private UserPointsLogMapper userPointsLogMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MockMvc mockMvc;

    /** 接口用例登录时产生的演示用户 id：清场时一起删掉，别把演示数据搞脏。 */
    private Long touchedUserId;

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("DELETE FROM user_points_log WHERE user_id = ?", TEST_USER);
        jdbcTemplate.update("DELETE FROM user_points WHERE user_id = ?", TEST_USER);
        if (touchedUserId != null) {
            jdbcTemplate.update("DELETE FROM user_points_log WHERE user_id = ?", touchedUserId);
            jdbcTemplate.update("DELETE FROM user_points WHERE user_id = ?", touchedUserId);
            touchedUserId = null;
        }
    }

    @Test
    @DisplayName("下单得分正确：88.60 元 × 青铜 1.00 倍 = 88 分（向下取整，不发 0.6 分）")
    void earnPointsByOrderAmount() {
        int expect = pointsService.calcOrderPoints(TEST_USER, new BigDecimal("88.60"));
        assertEquals(88, expect, "1 倍倍率下 88.60 元应得 88 分，小数部分向下取整丢掉");

        int actual = pointsService.earn(TEST_USER, expect, ORDER_A, "下单获得积分");
        assertEquals(88, actual);

        UserPoints account = userPointsMapper.selectByUserId(TEST_USER);
        assertNotNull(account, "发放成功后账户必须存在");
        assertEquals(88, account.getBalance(), "余额要真的加进去");
        assertEquals(88, account.getTotalEarned(), "累计获得同步增长（升级依据）");

        // 副作用必须落到流水上，且 balance_after 是真实变动后余额，不是占位的 0
        UserPointsLog log = userPointsLogMapper.selectByOrderAndType(ORDER_A, UserPointsLog.TYPE_EARN);
        assertNotNull(log, "每一笔发放都要有流水");
        assertEquals(88, log.getChangeAmount());
        assertEquals(88, log.getBalanceAfter(), "balance_after 必须回填成真实余额，否则对账无从做起");
        assertEquals(TEST_USER, log.getUserId());
    }

    @Test
    @DisplayName("重复发同一订单只发一次：第二次撞 uk_points_order_type，余额与流水都不变")
    void earnTwiceForSameOrderIsIdempotent() {
        int first = pointsService.earn(TEST_USER, 120, ORDER_B, "下单获得积分");
        int second = pointsService.earn(TEST_USER, 120, ORDER_B, "下单获得积分");

        assertEquals(120, first);
        assertEquals(0, second, "重复发放必须返回 0（已发过），不是抛异常也不是再发一次");

        UserPoints account = userPointsMapper.selectByUserId(TEST_USER);
        assertEquals(120, account.getBalance(), "重复请求不能把余额加成 240");
        assertEquals(120, account.getTotalEarned());

        Integer logCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM user_points_log WHERE order_id = ? AND type = 1",
                Integer.class, ORDER_B);
        assertEquals(1, logCount, "唯一索引保证同一订单只有一条获得流水");
    }

    @Test
    @DisplayName("金额为 0 不得分：0 元 / 负数金额返回 0，且不占用订单幂等位")
    void zeroAmountEarnsNothing() {
        assertEquals(0, pointsService.calcOrderPoints(TEST_USER, BigDecimal.ZERO));
        assertEquals(0, pointsService.calcOrderPoints(TEST_USER, new BigDecimal("-10.00")));
        assertEquals(0, pointsService.calcOrderPoints(TEST_USER, null));

        assertEquals(0, pointsService.earn(TEST_USER, 0, ORDER_C, "0 元单"));
        Integer logCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM user_points_log WHERE order_id = ?", Integer.class, ORDER_C);
        assertEquals(0, logCount, "0 分不写流水：否则会占掉 (order_id,type) 幂等位，补发时反被挡");
    }

    @Test
    @DisplayName("等级倍率生效：钻石 1.50 倍下 100 元得 150 分，而不是 100 分")
    void levelRateAffectsEarnedPoints() {
        // 造一个钻石会员：直接写累计积分再重算等级（模拟「攒够了」）
        pointsService.ensureAccount(TEST_USER);
        jdbcTemplate.update("UPDATE user_points SET total_earned = 10000 WHERE user_id = ?", TEST_USER);
        assertEquals(5, memberLevelService.recalcLevel(TEST_USER), "累计 10000 分应升到 5 级钻石");

        int expect = pointsService.calcOrderPoints(TEST_USER, new BigDecimal("100.00"));
        assertEquals(150, expect, "钻石倍率 1.50，100 元应得 150 分");

        pointsService.earn(TEST_USER, expect, ORDER_A, "下单获得积分");
        assertEquals(150, userPointsMapper.selectByUserId(TEST_USER).getBalance());
    }

    @Test
    @DisplayName("退款扣回：本单得的 100 分被扣回，余额归零；重复退款不再扣第二次")
    void refundTakesBackEarnedPoints() {
        pointsService.earn(TEST_USER, 100, ORDER_A, "下单获得积分");
        assertEquals(100, pointsService.balanceOf(TEST_USER));

        int refunded = pointsService.refundPoints(TEST_USER, ORDER_A);
        assertEquals(100, refunded, "本单得了 100 分，退款就该扣回 100 分");
        assertEquals(0, pointsService.balanceOf(TEST_USER));

        UserPointsLog refundLog = userPointsLogMapper.selectByOrderAndType(ORDER_A, UserPointsLog.TYPE_REFUND);
        assertNotNull(refundLog, "扣回也要留流水");
        assertEquals(-100, refundLog.getChangeAmount());
        assertEquals(0, refundLog.getBalanceAfter());

        assertEquals(0, pointsService.refundPoints(TEST_USER, ORDER_A), "同一单重复退款不能再扣");
        assertEquals(0, pointsService.balanceOf(TEST_USER));
    }

    @Test
    @DisplayName("退款扣回不会扣成负数：100 分已花掉 80，只扣剩下的 20")
    void refundNeverDrivesBalanceNegative() {
        pointsService.earn(TEST_USER, 100, ORDER_A, "下单获得积分");
        // 用户拿 80 分去兑换了（orderId 为 null：兑换不关联订单）
        pointsService.deduct(TEST_USER, 80, null, "积分兑换");
        assertEquals(20, pointsService.balanceOf(TEST_USER));

        int refunded = pointsService.refundPoints(TEST_USER, ORDER_A);
        assertEquals(20, refunded, "余额只剩 20，最多扣 20，不能扣成 -80");
        assertEquals(0, pointsService.balanceOf(TEST_USER),
                "余额不许为负：负余额会把异常态传染给后续所有积分操作");
    }

    @Test
    @DisplayName("顾客端账户接口可用：/api/user/points/account 返回等级与折扣，首次访问自动建账户")
    void accountEndpointReturnsLevelInfo() throws Exception {
        String token = login("13800138000");
        MvcResult result = mockMvc.perform(get("/api/user/points/account")
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.level").isNumber())
                .andExpect(jsonPath("$.data.levelName").isNotEmpty())
                .andExpect(jsonPath("$.data.pointsRate").isNumber())
                .andExpect(jsonPath("$.data.discountRate").isNumber())
                .andExpect(jsonPath("$.data.levelProgress").isNumber())
                .andReturn();
        // 记下演示用户 id，@AfterEach 会把这条积分账户删掉（演示库保持干净）。
        //
        // 注意转型：JsonPath 对小整数返回 Integer，直接赋给 Long 字段会抛
        // ClassCastException。用 Number 中转再取 longValue 才安全 ——
        // 这也是「read 返回值不能想当然当 Long」的通用坑。
        Number uid = JsonPath.read(result.getResponse().getContentAsString(), "$.data.userId");
        touchedUserId = uid == null ? null : uid.longValue();
    }

    private String login(String phone) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/user/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + phone + "\",\"code\":\"1234\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.token");
    }
}
