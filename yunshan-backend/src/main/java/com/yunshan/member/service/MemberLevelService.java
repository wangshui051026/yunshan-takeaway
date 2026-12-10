package com.yunshan.member.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.member.entity.MemberLevelRule;
import com.yunshan.member.entity.UserPoints;
import com.yunshan.member.mapper.MemberLevelRuleMapper;
import com.yunshan.member.mapper.UserPointsMapper;
import com.yunshan.member.vo.MemberLevelRuleVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 会员等级规则：档位维护、按累计积分算等级、折扣与倍率查询、等级重算。
 *
 * <p><b>为什么规则要落在表里（{@code member_level_rule}）而不是写成常量</b>：
 * 「白银要 500 分」「黄金打 92 折」是运营参数，不是技术常量。写死的话，
 * 每次调参都要改代码 + 发版 + 跑全量测试；放进表里，后台改一行立刻生效。
 * 代价是每次都要查一次库 —— 5 行小表走唯一索引，代价可以忽略，
 * 而换来的是「改完立刻对」这个更重要的性质（缓存的收益不足以抵消
 * 「后台改完顾客还看旧折扣」的困惑，所以这里刻意不加缓存）。
 *
 * <p><b>等级判定只认 {@code total_earned}（累计获得），不认 {@code balance}（余额）</b>：
 * 用户花积分换券不该掉级。否则「越活跃越吃亏」，会员体系会反过来赶客。
 *
 * <p><b>兜底顺序</b>：表为空时自动写入 5 档默认规则，并且读不到规则时
 * 一律退回「1 级、不打折、1 倍」——会员规则出问题，绝不能让下单算钱的主链路挂掉。
 */
@Service
public class MemberLevelService {

    private static final Logger log = LoggerFactory.getLogger(MemberLevelService.class);

    /** 最高档等级序号：默认 5 档，最后一档没有「下一级」。 */
    private static final int MAX_LEVEL = 5;

    /** 不打折 / 1 倍：规则缺失时的安全兜底，保证下单金额计算永远不会因缺规则而崩。 */
    private static final BigDecimal NO_DISCOUNT = new BigDecimal("1.00");

    private final MemberLevelRuleMapper memberLevelRuleMapper;
    private final UserPointsMapper userPointsMapper;

    public MemberLevelService(MemberLevelRuleMapper memberLevelRuleMapper,
                              UserPointsMapper userPointsMapper) {
        this.memberLevelRuleMapper = memberLevelRuleMapper;
        this.userPointsMapper = userPointsMapper;
    }

    // ------------------------------------------------------------------
    // 读：档位列表
    // ------------------------------------------------------------------

    /**
     * 列出所有等级档位（1 青铜 → 5 钻石）。
     *
     * <p>顺带确保表非空：第一次调用时若表是空的，自动写入默认 5 档。
     * 这样「新库首次部署」不需要人工跑初始化脚本，顾客第一次打开会员页就能看到档位。
     */
    public List<MemberLevelRuleVO> listRules() {
        List<MemberLevelRule> rules = ensureRules();
        List<MemberLevelRuleVO> result = new ArrayList<>(rules.size());
        for (MemberLevelRule rule : rules) {
            result.add(toVO(rule));
        }
        return result;
    }

    // ------------------------------------------------------------------
    // 读：算等级 / 折扣 / 倍率
    // ------------------------------------------------------------------

    /**
     * 按累计积分算等级。
     *
     * <p>从高档往低档扫，第一个「累计积分 ≥ 门槛」的档就是答案 —— 这样写的好处是
     * 门槛之间不需要连续（运营可以把白银设 500、黄金设 3000，中间的空档自动落白银）。
     * 分数低于所有门槛时给最低档（默认 1），新人不会因为 0 分而「没有等级」。
     */
    public int levelOf(int totalEarned) {
        List<MemberLevelRule> rules = ensureRules();
        for (int i = rules.size() - 1; i >= 0; i--) {
            MemberLevelRule rule = rules.get(i);
            if (rule.getMinPoints() == null) {
                continue;
            }
            if (totalEarned >= rule.getMinPoints()) {
                return rule.getLevel();
            }
        }
        return rules.isEmpty() ? 1 : rules.get(0).getLevel();
    }

    /** 该等级享受的折扣率（0.92 = 92 折）。查不到规则时返回 1.00，绝不返回 null。 */
    public BigDecimal discountRateOf(int level) {
        MemberLevelRule rule = ruleOf(level);
        return rule == null || rule.getDiscountRate() == null ? NO_DISCOUNT : rule.getDiscountRate();
    }

    /** 该等级的积分倍率（1.50 = 1 元得 1.5 分）。查不到时返回 1.00。 */
    public BigDecimal pointsRateOf(int level) {
        MemberLevelRule rule = ruleOf(level);
        return rule == null || rule.getPointsRate() == null ? BigDecimal.ONE : rule.getPointsRate();
    }

    /** 取某一档规则（Service 内部与展示层共用）；查不到返回 null。 */
    public MemberLevelRule ruleOf(int level) {
        for (MemberLevelRule rule : ensureRules()) {
            if (rule.getLevel() != null && rule.getLevel() == level) {
                return rule;
            }
        }
        return null;
    }

    /** 最高档序号，供「已是最高等级」判断（不写死在前端）。 */
    public int maxLevel() {
        List<MemberLevelRule> rules = ensureRules();
        return rules.isEmpty() ? MAX_LEVEL : rules.get(rules.size() - 1).getLevel();
    }

    // ------------------------------------------------------------------
    // 写：等级重算
    // ------------------------------------------------------------------

    /**
     * 重算某个用户的等级并落库。
     *
     * <p>为什么需要它：等级本该在「积分到账」时顺带更新，但运营改规则之后，
     * 存量用户的等级就与新的门槛脱节了（门槛从 500 降到 300，那批 400 分的用户
     * 该升白银却还停在青铜）。定时任务每天凌晨全量跑一遍，把这个偏差抹平。
     *
     * <p>只降不升是允许的：门槛调高时，低于新门槛的用户确实应该回落 ——
     * 但 {@code total_earned} 只增不减，所以「花积分导致掉级」永远不会发生。
     *
     * @return 重算后的等级
     */
    public int recalcLevel(Long userId) {
        UserPoints points = userPointsMapper.selectByUserId(userId);
        if (points == null) {
            // 没有账户不是错误：可能是刚注册、还没下过单的用户被定时任务扫到
            return 1;
        }
        int totalEarned = points.getTotalEarned() == null ? 0 : points.getTotalEarned();
        int target = levelOf(totalEarned);
        if (points.getLevel() == null || points.getLevel() != target) {
            userPointsMapper.updateLevel(userId, target);
        }
        return target;
    }

    /** 全量重算（定时任务调用）。单用户失败不影响其余，逐条记日志。 */
    public int recalcAll() {
        List<Long> userIds = userPointsMapper.selectAllUserIds();
        int changed = 0;
        for (Long userId : userIds) {
            try {
                int target = recalcLevel(userId);
                changed++;
                log.debug("等级重算 userId={} level={}", userId, target);
            } catch (Exception e) {
                // 一个用户算错不该让整批任务中断，否则「每天都从同一个坏用户开始」永远走不到后面
                log.error("等级重算失败 userId={}", userId, e);
            }
        }
        return changed;
    }

    // ------------------------------------------------------------------
    // 写：规则维护（后台 CRUD）
    // ------------------------------------------------------------------

    /**
     * 新增一档规则。
     *
     * <p>校验三件事：等级号不能与已有档位重复、门槛不能低于前一档、折扣与倍率必须在合理区间。
     * 门槛必须单调递增是硬要求 —— {@link #levelOf} 依赖「从高往低扫第一个达标」，
     * 门槛乱序会让同一批用户算出随机等级。
     */
    @Transactional(rollbackFor = Exception.class)
    public MemberLevelRuleVO createRule(MemberLevelRule rule) {
        validateRule(rule, null);
        MemberLevelRule entity = new MemberLevelRule();
        entity.setLevel(rule.getLevel());
        entity.setName(trimToNull(rule.getName()) == null ? "等级" + rule.getLevel() : rule.getName().trim());
        entity.setMinPoints(rule.getMinPoints());
        entity.setPointsRate(normalizeRate(rule.getPointsRate()));
        entity.setDiscountRate(rule.getDiscountRate() == null ? NO_DISCOUNT : rule.getDiscountRate());
        entity.setIcon(trimToNull(rule.getIcon()));
        entity.setBenefits(trimToNull(rule.getBenefits()));
        memberLevelRuleMapper.insert(entity);
        log.info("新增等级规则 level={} minPoints={}", entity.getLevel(), entity.getMinPoints());
        return toVO(entity);
    }

    /**
     * 修改一档规则。
     *
     * <p>改完不主动重算等级：重算要扫全表，把它塞进一个 HTTP 请求里会让后台按钮卡住。
     * 交给 {@link MemberLevelScheduler} 凌晨统一结算，页面提示「等级将在次日生效」。
     */
    @Transactional(rollbackFor = Exception.class)
    public MemberLevelRuleVO updateRule(Long id, MemberLevelRule rule) {
        MemberLevelRule existing = memberLevelRuleMapper.selectById(id);
        if (existing == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "等级规则不存在，请刷新后重试");
        }
        rule.setLevel(existing.getLevel());   // 等级号不可改：改了等于换一档，请删了重建
        validateRule(rule, existing.getLevel());

        existing.setName(trimToNull(rule.getName()) == null ? existing.getName() : rule.getName().trim());
        existing.setMinPoints(rule.getMinPoints() == null ? existing.getMinPoints() : rule.getMinPoints());
        existing.setPointsRate(rule.getPointsRate() == null ? existing.getPointsRate()
                : normalizeRate(rule.getPointsRate()));
        existing.setDiscountRate(rule.getDiscountRate() == null ? existing.getDiscountRate()
                : rule.getDiscountRate());
        existing.setIcon(trimToNull(rule.getIcon()));
        existing.setBenefits(trimToNull(rule.getBenefits()));
        memberLevelRuleMapper.updateById(existing);
        log.info("等级规则已更新 level={} minPoints={} discount={}",
                existing.getLevel(), existing.getMinPoints(), existing.getDiscountRate());
        return toVO(existing);
    }

    /**
     * 删除一档规则。
     *
     * <p>两条拦截，都是为了不留下「查不到规则的等级」：
     * <ol>
     *   <li><b>最低档不许删</b>：0 分新人必须有一个落脚点，删掉之后 {@link #levelOf}
     *       会对所有低分用户返回一个不存在的档位；</li>
     *   <li><b>还有该等级的会员时不许删</b>：要删先把人重算走，否则那些人查折扣会拿到兜底的
     *       1.00（等于悄悄取消了他们的权益，用户无从得知）。</li>
     * </ol>
     */
    @Transactional(rollbackFor = Exception.class)
    public void deleteRule(Long id) {
        MemberLevelRule existing = memberLevelRuleMapper.selectById(id);
        if (existing == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "等级规则不存在，请刷新后重试");
        }
        int minLevel = ensureRules().get(0).getLevel();
        if (existing.getLevel() != null && existing.getLevel() == minLevel) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "最低等级「" + existing.getName() + "」不能删除：0 分会员需要有落脚档位");
        }
        Long holders = userPointsMapper.selectCount(
                new LambdaQueryWrapper<UserPoints>().eq(UserPoints::getLevel, existing.getLevel()));
        if (holders != null && holders > 0) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "还有 " + holders + " 位会员处于「" + existing.getName()
                            + "」，先把他们调到其他等级再删除");
        }
        memberLevelRuleMapper.deleteById(id);
        log.info("等级规则已删除 level={}", existing.getLevel());
    }

    // ------------------------------------------------------------------
    // 内部：默认规则与校验
    // ------------------------------------------------------------------

    /**
     * 确保规则表非空；空则写入默认 5 档。
     *
     * <p>默认档位（写在这里而不是 SQL 脚本里，是为了让「新账号首次打开会员页」也能自愈）：
     * 青铜 0 分 / 白银 500 分 95 折 / 黄金 2000 分 92 折 /
     * 铂金 5000 分 9 折 / 钻石 10000 分 88 折。
     *
     * <p>倍率随档位递增 1.00 → 1.50，理由：折扣是「省钱」，倍率是「多赚」，
     * 两个维度一起抬，会员升级的动力才够。
     */
    public List<MemberLevelRule> ensureRules() {
        List<MemberLevelRule> rules = memberLevelRuleMapper.selectAllOrderByLevel();
        if (rules != null && !rules.isEmpty()) {
            return rules;
        }
        synchronized (this) {
            rules = memberLevelRuleMapper.selectAllOrderByLevel();
            if (rules != null && !rules.isEmpty()) {
                return rules;
            }
            List<MemberLevelRule> defaults = defaultRules();
            for (MemberLevelRule rule : defaults) {
                try {
                    memberLevelRuleMapper.insert(rule);
                } catch (Exception e) {
                    // 并发下另一个线程刚好插入了同一档（uk_level 冲突）：忽略即可，读回来就行
                    log.debug("默认等级规则已存在 level={}", rule.getLevel());
                }
            }
            log.info("会员等级规则表为空，已初始化默认 {} 档", defaults.size());
            return memberLevelRuleMapper.selectAllOrderByLevel();
        }
    }

    /** 默认 5 档规则（不含 id，插入时自增）。 */
    private List<MemberLevelRule> defaultRules() {
        List<MemberLevelRule> list = new ArrayList<>(MAX_LEVEL);
        list.add(defaultRule(1, "青铜", 0, "1.00", "1.00", "🎉", "注册即享，消费 1 元得 1 分"));
        list.add(defaultRule(2, "白银", 500, "1.10", "0.95", "🥈", "95 折，消费 1 元得 1.1 分"));
        list.add(defaultRule(3, "黄金", 2000, "1.20", "0.92", "🥇", "92 折，消费 1 元得 1.2 分"));
        list.add(defaultRule(4, "铂金", 5000, "1.30", "0.90", "💎", "9 折，消费 1 元得 1.3 分"));
        list.add(defaultRule(5, "钻石", 10000, "1.50", "0.88", "👑", "88 折，消费 1 元得 1.5 分"));
        return list;
    }

    private MemberLevelRule defaultRule(int level, String name, int minPoints,
                                       String pointsRate, String discountRate,
                                       String icon, String benefits) {
        MemberLevelRule rule = new MemberLevelRule();
        rule.setLevel(level);
        rule.setName(name);
        rule.setMinPoints(minPoints);
        rule.setPointsRate(new BigDecimal(pointsRate));
        rule.setDiscountRate(new BigDecimal(discountRate));
        rule.setIcon(icon);
        rule.setBenefits(benefits);
        return rule;
    }

    /**
     * 规则合法性校验。
     *
     * @param selfLevel 更新时传当前等级（排除自己跟自己的比较）；新增传 null
     */
    private void validateRule(MemberLevelRule rule, Integer selfLevel) {
        if (rule.getLevel() == null || rule.getLevel() < 1) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "等级号必须 ≥ 1");
        }
        if (selfLevel == null) {
            Long dup = memberLevelRuleMapper.selectCount(
                    new LambdaQueryWrapper<MemberLevelRule>().eq(MemberLevelRule::getLevel, rule.getLevel()));
            if (dup != null && dup > 0) {
                throw new BusinessException(ErrorCode.PARAM_ERROR,
                        "等级 " + rule.getLevel() + " 已存在，请换一个等级号或直接编辑原档位");
            }
        }
        if (rule.getMinPoints() == null || rule.getMinPoints() < 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "升级门槛积分不能为负");
        }
        BigDecimal discount = rule.getDiscountRate();
        if (discount != null && (discount.compareTo(new BigDecimal("0.10")) < 0
                || discount.compareTo(BigDecimal.ONE) > 0)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "折扣率只能填 0.10–1.00（0.92 表示 92 折，1.00 表示不打折）");
        }
        BigDecimal rate = rule.getPointsRate();
        if (rate != null && (rate.compareTo(new BigDecimal("0.10")) < 0
                || rate.compareTo(new BigDecimal("10.00")) > 0)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "积分倍率只能填 0.10–10.00（1.50 表示 1 元得 1.5 分）");
        }
        // 门槛必须随等级递增：levelOf 从高往低扫第一个达标的档，乱序会让结果取决于数组顺序
        for (MemberLevelRule other : memberLevelRuleMapper.selectAllOrderByLevel()) {
            if (selfLevel != null && other.getLevel() != null && other.getLevel().equals(selfLevel)) {
                continue;
            }
            if (other.getMinPoints() == null) {
                continue;
            }
            boolean otherIsLower = other.getLevel() < rule.getLevel();
            if (otherIsLower && other.getMinPoints() > rule.getMinPoints()) {
                throw new BusinessException(ErrorCode.PARAM_ERROR,
                        "等级 " + rule.getLevel() + " 的门槛不能低于等级 " + other.getLevel()
                                + "（" + other.getMinPoints() + " 分）");
            }
            if (!otherIsLower && other.getMinPoints() < rule.getMinPoints()) {
                throw new BusinessException(ErrorCode.PARAM_ERROR,
                        "等级 " + rule.getLevel() + " 的门槛不能高于等级 " + other.getLevel()
                                + "（" + other.getMinPoints() + " 分）");
            }
        }
    }

    private BigDecimal normalizeRate(BigDecimal rate) {
        if (rate == null) {
            return BigDecimal.ONE;
        }
        return rate.setScale(2, BigDecimal.ROUND_HALF_UP);
    }

    private MemberLevelRuleVO toVO(MemberLevelRule rule) {
        MemberLevelRuleVO vo = new MemberLevelRuleVO();
        vo.setId(rule.getId());
        vo.setLevel(rule.getLevel());
        vo.setName(rule.getName());
        vo.setMinPoints(rule.getMinPoints());
        vo.setPointsRate(rule.getPointsRate());
        vo.setDiscountRate(rule.getDiscountRate());
        vo.setIcon(rule.getIcon());
        vo.setBenefits(rule.getBenefits());
        vo.setDiscountText(discountText(rule.getDiscountRate()));
        vo.setRateText(rateText(rule.getPointsRate()));
        return vo;
    }

    /**
     * 折扣文案：0.95 → 「95 折」，0.90 → 「9 折」，1.00 → 「不打折」。
     *
     * <p>中文习惯里 0.9 说「9 折」不说「90 折」，0.95 说「95 折」，
     * 所以整十的百分数要再除 10。放在后端算，是因为后台与小程序
     * 各写一份必然会有一天不一致。
     */
    public static String discountText(BigDecimal discountRate) {
        if (discountRate == null) {
            return "不打折";
        }
        BigDecimal percent = discountRate.multiply(new BigDecimal("100")).stripTrailingZeros();
        if (percent.compareTo(new BigDecimal("100")) == 0) {
            return "不打折";
        }
        if (percent.stripTrailingZeros().scale() <= 0) {
            long value = percent.longValue();
            return (value % 10 == 0 ? String.valueOf(value / 10) : String.valueOf(value)) + " 折";
        }
        return percent.toPlainString() + " 折";
    }

    /** 倍率文案：1.50 → 「1 元 = 1.5 分」，1.00 → 「1 元 = 1 分」。 */
    public static String rateText(BigDecimal pointsRate) {
        BigDecimal rate = pointsRate == null ? BigDecimal.ONE : pointsRate.stripTrailingZeros();
        return "1 元 = " + rate.toPlainString() + " 分";
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** 给测试与统计用的只读快照（避免调用方为了读档位自己去拼查询）；表空时会先初始化。 */
    public List<MemberLevelRule> snapshot() {
        List<MemberLevelRule> rules = ensureRules();
        return rules == null ? Collections.<MemberLevelRule>emptyList() : rules;
    }
}
