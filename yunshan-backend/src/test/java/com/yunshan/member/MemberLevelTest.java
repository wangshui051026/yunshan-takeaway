package com.yunshan.member;

import com.yunshan.member.entity.MemberLevelRule;
import com.yunshan.member.mapper.MemberLevelRuleMapper;
import com.yunshan.member.mapper.UserPointsMapper;
import com.yunshan.member.service.MemberLevelScheduler;
import com.yunshan.member.service.MemberLevelService;
import com.yunshan.member.service.PointsService;
import com.yunshan.member.vo.MemberLevelRuleVO;
import com.yunshan.member.vo.PointsAccountVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 会员等级（W12）：档位边界、折扣率、积分倍率、升级进度百分比。
 *
 * <p>边界用例覆盖会被「差一分」问到的四个点：<b>499 / 500 / 1999 / 2000</b>。
 * 门槛是闭区间左端（{@code totalEarned >= minPoints} 即达标），
 * 所以 499 还是青铜、500 就变白银 —— 这条如果写成 {@code >}，
 * 用户会在刚好 500 分时看到「还差 1 分」这种无法解释的界面。
 *
 * <p>进度百分比用「当前档 → 下一档」这一段做分母，不是从 0 算起；
 * 用例里把这个算法的具体数值钉死，防止以后有人「顺手改成从 0 算」。
 */
@SpringBootTest
@com.yunshan.testsupport.CleanExtensionTables
class MemberLevelTest {

    private static final long TEST_USER = 9_900_000_003L;

    @Autowired
    private MemberLevelService memberLevelService;

    @Autowired
    private PointsService pointsService;

    @Autowired
    private UserPointsMapper userPointsMapper;

    @Autowired
    private MemberLevelRuleMapper memberLevelRuleMapper;

    @Autowired
    private MemberLevelScheduler memberLevelScheduler;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("DELETE FROM user_points_log WHERE user_id = ?", TEST_USER);
        jdbcTemplate.update("DELETE FROM user_points WHERE user_id = ?", TEST_USER);
    }

    @Test
    @DisplayName("各档位边界：0/499 青铜，500/1999 白银，2000/4999 黄金，5000 铂金，10000 钻石")
    void levelBoundaries() {
        assertEquals(1, memberLevelService.levelOf(0), "0 分是青铜（0 分新人必须有落脚档位）");
        assertEquals(1, memberLevelService.levelOf(499), "499 分还差 1 分，仍是青铜");
        assertEquals(2, memberLevelService.levelOf(500), "500 分刚好达标白银（闭区间左端）");
        assertEquals(2, memberLevelService.levelOf(1999), "1999 分还是白银");
        assertEquals(3, memberLevelService.levelOf(2000), "2000 分升黄金");
        assertEquals(3, memberLevelService.levelOf(4999));
        assertEquals(4, memberLevelService.levelOf(5000), "5000 分升铂金");
        assertEquals(4, memberLevelService.levelOf(9999));
        assertEquals(5, memberLevelService.levelOf(10000), "10000 分升钻石");
        assertEquals(5, memberLevelService.levelOf(999999), "超过最高档依然是钻石，不会溢出成 6 级");
    }

    @Test
    @DisplayName("折扣率正确：青铜 1.00 不打折，白银 0.95，黄金 0.92，铂金 0.90，钻石 0.88")
    void discountRatePerLevel() {
        assertEquals(0, memberLevelService.discountRateOf(1).compareTo(new BigDecimal("1.00")));
        assertEquals(0, memberLevelService.discountRateOf(2).compareTo(new BigDecimal("0.95")));
        assertEquals(0, memberLevelService.discountRateOf(3).compareTo(new BigDecimal("0.92")));
        assertEquals(0, memberLevelService.discountRateOf(4).compareTo(new BigDecimal("0.90")));
        assertEquals(0, memberLevelService.discountRateOf(5).compareTo(new BigDecimal("0.88")));

        // 不存在的等级必须返回「不打折」而不是 null：null 会让下单算钱直接 NPE
        assertNotNull(memberLevelService.discountRateOf(99));
        assertEquals(0, memberLevelService.discountRateOf(99).compareTo(new BigDecimal("1.00")));

        // 90 元 × 0.92（黄金）= 82.80 元，验证折扣能真的乘出钱来
        BigDecimal payable = new BigDecimal("90.00").multiply(memberLevelService.discountRateOf(3));
        assertEquals(0, payable.compareTo(new BigDecimal("82.80")));
    }

    @Test
    @DisplayName("积分倍率正确：青铜 1.00 / 白银 1.10 / 黄金 1.20 / 铂金 1.30 / 钻石 1.50，缺失时兜底 1.00")
    void pointsRatePerLevel() {
        assertEquals(0, memberLevelService.pointsRateOf(1).compareTo(new BigDecimal("1.00")));
        assertEquals(0, memberLevelService.pointsRateOf(2).compareTo(new BigDecimal("1.10")));
        assertEquals(0, memberLevelService.pointsRateOf(3).compareTo(new BigDecimal("1.20")));
        assertEquals(0, memberLevelService.pointsRateOf(4).compareTo(new BigDecimal("1.30")));
        assertEquals(0, memberLevelService.pointsRateOf(5).compareTo(new BigDecimal("1.50")));
        assertNotNull(memberLevelService.pointsRateOf(99), "查不到规则要兜底 1.00，不能返回 null");

        // 倍率真的参与了算分：黄金 1.20 × 50 元 = 60 分
        jdbcTemplate.update("INSERT INTO user_points (user_id, balance, total_earned, level) "
                + "VALUES (?, 0, 2000, 3)", TEST_USER);
        assertEquals(60, pointsService.calcOrderPoints(TEST_USER, new BigDecimal("50.00")));
    }

    @Test
    @DisplayName("进度百分比：以「当前档→下一档」为分母，白银 1250 分是 50%，不是 62%")
    void levelProgressPercentage() {
        // 白银档：500 → 2000，跨度 1500；1250 分正好走完一半
        jdbcTemplate.update("INSERT INTO user_points (user_id, balance, total_earned, level) "
                + "VALUES (?, 1250, 1250, 2)", TEST_USER);
        PointsAccountVO account = pointsService.getAccount(TEST_USER);
        assertEquals(2, account.getLevel());
        assertEquals("白银", account.getLevelName());
        assertEquals(3, account.getNextLevel());
        assertEquals("黄金", account.getNextLevelName());
        assertEquals(750, account.getPointsToNextLevel(), "还差 2000-1250=750 分");
        assertEquals(50, account.getLevelProgress(),
                "进度按 500→2000 这一段算：(1250-500)/(2000-500)=50%");

        // 刚升到白银（恰好 500 分）：进度 0%，还差 1500
        jdbcTemplate.update("UPDATE user_points SET total_earned = 500 WHERE user_id = ?", TEST_USER);
        PointsAccountVO justUpgraded = pointsService.getAccount(TEST_USER);
        assertEquals(0, justUpgraded.getLevelProgress());
        assertEquals(1500, justUpgraded.getPointsToNextLevel());

        // 最高档：没有下一级，进度固定 100%
        jdbcTemplate.update("UPDATE user_points SET total_earned = 20000, level = 5 WHERE user_id = ?", TEST_USER);
        PointsAccountVO top = pointsService.getAccount(TEST_USER);
        assertEquals(5, top.getLevel());
        assertNull(top.getNextLevel(), "钻石没有下一档");
        assertEquals(0, top.getPointsToNextLevel());
        assertEquals(100, top.getLevelProgress());
    }

    @Test
    @DisplayName("等级重算：等级落后的老会员会被拉回正确档位；花掉积分不影响等级（只看累计）")
    void recalcUpgradesExistingMembers() {
        // 累计 500 分但等级还停在 1（历史数据 / 规则调整后没重算的典型状态）
        jdbcTemplate.update("INSERT INTO user_points (user_id, balance, total_earned, level) "
                + "VALUES (?, 500, 500, 1)", TEST_USER);
        assertEquals(1, userPointsMapper.selectByUserId(TEST_USER).getLevel(), "重算前确实是 1 级");

        assertEquals(2, memberLevelService.recalcLevel(TEST_USER), "500 分应升白银");
        assertEquals(2, userPointsMapper.selectByUserId(TEST_USER).getLevel(), "等级要真的落库");

        // 花掉积分（balance 减少，total_earned 不变）不该降级
        jdbcTemplate.update("UPDATE user_points SET balance = 0 WHERE user_id = ?", TEST_USER);
        assertEquals(2, memberLevelService.recalcLevel(TEST_USER),
                "花积分不掉级：等级只看累计获得，不看当前余额");
        assertEquals(0, userPointsMapper.selectByUserId(TEST_USER).getBalance());
    }

    @Test
    @DisplayName("默认 5 档规则齐备且单调递增；折扣文案是「95 折」「9 折」「不打折」")
    void defaultRulesAreCompleteAndReadable() {
        List<MemberLevelRuleVO> rules = memberLevelService.listRules();
        assertTrue(rules.size() >= 5, "默认应有 5 档：青铜/白银/黄金/铂金/钻石");

        int lastMin = -1;
        for (MemberLevelRuleVO rule : rules) {
            assertNotNull(rule.getName());
            assertTrue(rule.getMinPoints() >= lastMin,
                    "门槛必须随等级递增，否则 levelOf 的「从高往低扫」会算出随机等级");
            lastMin = rule.getMinPoints();
        }
        // 按等级号定位而不是按下标：允许运营新增档位，但不允许既有档位名/门槛被改错
        assertEquals("青铜", ruleAt(rules, 1).getName());
        assertEquals(0, ruleAt(rules, 1).getMinPoints().intValue());
        assertEquals("白银", ruleAt(rules, 2).getName());
        assertEquals(500, ruleAt(rules, 2).getMinPoints().intValue());
        assertEquals("黄金", ruleAt(rules, 3).getName());
        assertEquals(2000, ruleAt(rules, 3).getMinPoints().intValue());
        assertEquals("铂金", ruleAt(rules, 4).getName());
        assertEquals(5000, ruleAt(rules, 4).getMinPoints().intValue());
        assertEquals("钻石", ruleAt(rules, 5).getName());
        assertEquals(10000, ruleAt(rules, 5).getMinPoints().intValue());

        assertEquals("95 折", MemberLevelService.discountText(new BigDecimal("0.95")));
        assertEquals("9 折", MemberLevelService.discountText(new BigDecimal("0.90")));
        assertEquals("不打折", MemberLevelService.discountText(new BigDecimal("1.00")));
        assertEquals("1 元 = 1.5 分", MemberLevelService.rateText(new BigDecimal("1.50")));
    }

    /** 按等级号取一档（找不到就失败，避免下标越界掩盖「档位缺失」）。 */
    private MemberLevelRuleVO ruleAt(List<MemberLevelRuleVO> rules, int level) {
        for (MemberLevelRuleVO rule : rules) {
            if (rule.getLevel() != null && rule.getLevel() == level) {
                return rule;
            }
        }
        throw new AssertionError("等级 " + level + " 的规则缺失");
    }

    @Test
    @DisplayName("规则表非空时不会重复初始化：连调两次 listRules 仍是 5 档")
    void ensureRulesIsIdempotent() {
        Long before = memberLevelRuleMapper.countRules();
        memberLevelService.ensureRules();
        memberLevelService.ensureRules();
        assertEquals(before, memberLevelRuleMapper.countRules(),
                "初始化必须幂等：否则每次调用都会多插 5 档，最终 uk_level 报错");
    }

    @Test
    @DisplayName("定时任务可手动触发：返回处理人数，且跑完不存在等级不一致的会员")
    void schedulerRecalcNowLeavesNoMismatch() {
        jdbcTemplate.update("INSERT INTO user_points (user_id, balance, total_earned, level) "
                + "VALUES (?, 0, 2000, 1)", TEST_USER);
        int processed = memberLevelScheduler.recalcNow();
        assertTrue(processed >= 1, "至少要处理上面造出来的这位会员");
        assertEquals(3, userPointsMapper.selectByUserId(TEST_USER).getLevel(),
                "2000 分重算后应为黄金（原来错误地停在 1 级）");
        assertEquals(0, memberLevelScheduler.countMismatched(), "重算完成后不应再有等级不一致");
    }
}
