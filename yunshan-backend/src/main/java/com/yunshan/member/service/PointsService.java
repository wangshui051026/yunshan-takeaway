package com.yunshan.member.service;

import com.yunshan.member.entity.UserPoints;
import com.yunshan.member.entity.UserPointsLog;
import com.yunshan.member.mapper.UserPointsLogMapper;
import com.yunshan.member.mapper.UserPointsMapper;
import com.yunshan.member.vo.PointsAccountVO;
import com.yunshan.member.vo.PointsLogVO;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.common.util.MoneyUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 积分核心：账户总览、发放、扣减、抵扣换算、退款扣回、后台调整、流水。
 *
 * <p><b>十二条业务规则，每条都写清了为什么</b>：
 * <ol>
 *   <li><b>发放幂等靠唯一索引，不靠先查后插。</b>流水表有
 *       {@code uk_points_order_type(order_id, type)}：直接 insert，撞
 *       {@link DuplicateKeyException} 就说明这单已经发过，安静返回 0。
 *       先 select 再 insert 在并发下必然漏（两个请求都查到「没有」，都插），
 *       而且这种漏发/重发只有在对账时才会被发现。</li>
 *   <li><b>余额只走单条原子 UPDATE。</b>加用 {@code balance = balance + delta}，
 *       扣用 {@code WHERE balance >= points} 的 CAS。任何「读余额→算新值→写回」
 *       的写法在并发下都会丢更新。</li>
 *   <li><b>等级只认 total_earned（累计获得），不认 balance。</b>
 *       用户花积分换券不该掉级 —— 会员等级衡量的是历史贡献，不是当前存款。</li>
 *   <li><b>100 积分 = 1 元。</b>整数比例，用户能自己口算。这是整个抵扣体系唯一的汇率，
 *       写在 {@link #POINTS_PER_YUAN}，任何时候不要在别处再算一遍。</li>
 *   <li><b>单笔订单最多抵扣订单金额的 50%。</b>留一半必须真金白银付 ——
 *       否则 0 元单会绕过支付链路，退款的金额基准也变成 0，售后无从谈起。</li>
 *   <li><b>0 元订单不得分。</b>金额为 0 说明全额抵扣或免单，此时再发积分等于
 *       凭空印钱：抵掉 50% 再拿满额积分，多来几次就能白拿。</li>
 *   <li><b>积分向下取整。</b>12.9 分只发 12 分，不四舍五入。舍入方向统一向上会让
 *       每单多 0.5 分，长期是笔隐形支出；向下取整对用户可解释（不满 1 分不发）。</li>
 *   <li><b>退款扣回不扣成负数。</b>用户可能已经把分花了，扣回时按「有多少扣多少」，
 *       系统兜住差额。让余额变负数会把「余额为负」这个异常态传染给后续所有操作。</li>
 *   <li><b>每次变动都写流水，且流水里的 balance_after 必须真实。</b>
 *       有了它，任何一行都能自证「上一行余额 + 本行变动 = 本行余额」。</li>
 *   <li><b>账户不存在时自动初始化。</b>顾客第一次进会员页不该看到 500，
 *       也不该看到「余额 0 但没等级」。初始化同样是 insert + 撞唯一索引忽略。</li>
 *   <li><b>规则缺失时退回「1 级、1 倍、不打折」。</b>会员规则是运营参数，
 *       它出问题绝不能让下单算钱的主链路挂掉。</li>
 *   <li><b>所有写方法都带 {@code rollbackFor = Exception.class}。</b>
 *       积分流水与余额必须同生共死，只写一半就是脏账。</li>
 * </ol>
 */
@Service
public class PointsService {

    private static final Logger log = LoggerFactory.getLogger(PointsService.class);

    /** 积分兑换汇率：100 积分 = 1 元（唯一口径，别处不要再算）。 */
    public static final int POINTS_PER_YUAN = 100;

    /** 单笔订单最多抵扣订单金额的比例：50%。留一半必须真付。 */
    public static final BigDecimal MAX_DEDUCT_RATIO = new BigDecimal("0.50");

    /** 流水列表默认条数 / 上限（再大对用户没有意义，还拖慢接口）。 */
    private static final int DEFAULT_LOG_LIMIT = 20;
    private static final int MAX_LOG_LIMIT = 100;

    private final UserPointsMapper userPointsMapper;
    private final UserPointsLogMapper userPointsLogMapper;
    private final MemberLevelService memberLevelService;
    private final com.yunshan.user.mapper.OrderMapper orderMapper;

    public PointsService(UserPointsMapper userPointsMapper,
                         UserPointsLogMapper userPointsLogMapper,
                         MemberLevelService memberLevelService,
                         com.yunshan.user.mapper.OrderMapper orderMapper) {
        this.userPointsMapper = userPointsMapper;
        this.userPointsLogMapper = userPointsLogMapper;
        this.memberLevelService = memberLevelService;
        this.orderMapper = orderMapper;
    }

    // ==================================================================
    // 一、账户总览
    // ==================================================================

    /**
     * 账户总览：余额、累计、等级、下一等级还差多少、折扣率、进度百分比。
     *
     * <p>没有账户时自动初始化（微信授权登录当天就进过会员页的用户很常见），
     * 初始化后立刻返回，不抛「账户不存在」—— 那不是错误，是首次访问。
     */
    @Transactional(rollbackFor = Exception.class)
    public PointsAccountVO getAccount(Long userId) {
        requireUserId(userId);
        UserPoints account = ensureAccount(userId);
        return buildAccountVO(account);
    }

    /** 只取余额（下单前算「最多能用多少积分」时用，省掉一次 join）。 */
    public int balanceOf(Long userId) {
        UserPoints account = userPointsMapper.selectByUserId(userId);
        return account == null || account.getBalance() == null ? 0 : account.getBalance();
    }

    /**
     * 确保账户存在：没有就插一条 0 分的。
     *
     * <p>插入同样可能撞 {@code uk_points_user}（两个并发请求同时首次访问），
     * 撞了就回读 —— 这与「先查后插」的区别在于：插入是原子的，冲突由数据库判定，
     * 我们只是把「冲突」当成「已经有人建好了」来处理。
     */
    @Transactional(rollbackFor = Exception.class)
    public UserPoints ensureAccount(Long userId) {
        UserPoints account = userPointsMapper.selectByUserId(userId);
        if (account != null) {
            return account;
        }
        UserPoints fresh = new UserPoints();
        fresh.setUserId(userId);
        fresh.setBalance(0);
        fresh.setTotalEarned(0);
        fresh.setLevel(1);
        try {
            userPointsMapper.insert(fresh);
            return fresh;
        } catch (DuplicateKeyException e) {
            // 并发首次访问：另一个请求刚建好，回读即可
            UserPoints existing = userPointsMapper.selectByUserId(userId);
            if (existing == null) {
                throw new BusinessException(ErrorCode.SERVER_ERROR, "积分账户初始化失败，请稍后重试");
            }
            return existing;
        }
    }

    // ==================================================================
    // 二、发放积分
    // ==================================================================

    /**
     * 获得积分（下单支付成功后调用）。
     *
     * <p><b>幂等机制（本模块最关键的一段）</b>：
     * <ol>
     *   <li>直接 insert 流水，{@code type = 1}（下单获得）；</li>
     *   <li>{@code uk_points_order_type(order_id, type)} 挡重复；</li>
     *   <li>撞 {@link DuplicateKeyException} = 这单已经发过，直接返回 0。</li>
     * </ol>
     * 全程<b>没有一次「先查有没有发过」</b>。先查后插在并发下有两个问题：
     * 一是两个请求同时查到「没有」然后都插（唯一索引能挡住重复，但代码路径会变成异常）；
     * 二是它给人一种「已经防住了」的错觉，从而在没建唯一索引的新场景上照抄，
     * 那里就真的重发了。
     *
     * <p>流水先落、余额后加，是刻意的顺序：如果反过来（先加余额再插流水），
     * 那么插流水撞唯一索引时余额已经加了，只能靠事务回滚兜住；
     * 而插流水在前时，重复请求根本走不到加余额那一步。
     *
     * <p>{@code balance_after} 先写 0 再回填：插入那一刻还不知道变动后余额
     * （要等原子 UPDATE 之后），而列是 NOT NULL，所以先占位再回填。
     * 回填失败会随事务一起回滚，不会留下假的 0。
     *
     * @param points  得分（≤ 0 时静默返回 0，不写流水 —— 0 分订单不该占用订单幂等位）
     * @param orderId 关联订单；为 null 表示非订单来源（如活动赠送），此时唯一索引不生效
     * @return 实际发放的积分；重复发放或 0 分返回 0
     */
    @Transactional(rollbackFor = Exception.class)
    public int earn(Long userId, int points, Long orderId, String remark) {
        requireUserId(userId);
        if (points <= 0) {
            // 0 元订单 / 倍率取整后为 0：不发也不记，避免占掉 (order_id, type) 的幂等位
            log.debug("积分为 {} 无需发放 userId={} orderId={}", points, userId, orderId);
            return 0;
        }
        ensureAccount(userId);

        UserPointsLog record = new UserPointsLog();
        record.setUserId(userId);
        record.setChangeAmount(points);
        // 占位值，下面会用真实余额回填
        record.setBalanceAfter(0);
        record.setType(UserPointsLog.TYPE_EARN);
        record.setOrderId(orderId);
        record.setRemark(remark == null ? "下单获得积分" : remark);
        try {
            userPointsLogMapper.insert(record);
        } catch (DuplicateKeyException e) {
            // 唯一索引说：这单已经发过了。这不是异常，是幂等在起作用
            log.info("订单积分已发放过，本次跳过 userId={} orderId={} points={}", userId, orderId, points);
            return 0;
        }

        int rows = userPointsMapper.addBalance(userId, points);
        if (rows != 1) {
            throw new BusinessException(ErrorCode.SERVER_ERROR, "积分入账失败，请稍后重试");
        }
        fillBalanceAfter(record.getId(), userId);

        // 回写订单的「本单获得积分」，供订单详情页直接展示。
        // 包在 try 里是刻意的：这一列只影响展示，缺列/旧库未执行 schema-extension 时
        // 宁可少显示一个数字，也不能让「分已经进了账户」的这笔发放因为回写失败而崩掉。
        if (orderId != null) {
            try {
                userPointsMapper.fillOrderPointsEarned(orderId, points);
            } catch (Exception e) {
                log.warn("回写订单积分失败（不影响发放）orderId={} points={}：{}",
                        orderId, points, e.getMessage());
            }
        }

        // 累计积分变了，等级可能升；规则由 member_level_rule 决定，不在代码里写死门槛
        memberLevelService.recalcLevel(userId);
        log.info("积分发放 userId={} points={} orderId={}", userId, points, orderId);
        return points;
    }

    // ==================================================================
    // 三、扣减积分
    // ==================================================================

    /**
     * 按订单结算积分：算出该得多少再发放，一步到底。
     *
     * <p>给「支付成功后发积分」这个场景用。为什么要有这个薄封装：
     * 调用方（支付回调 / 补偿任务）手上只有一个 orderId，让它自己去查订单、
     * 查金额、算倍率、再调 {@code earn}，等于把「积分怎么算」复制到调用方去。
     *
     * <p>幂等继承自 {@link #earn}：同一订单重复结算只会发一次。
     *
     * @return 实际发放的积分；已发过或金额为 0 时返回 0
     */
    @Transactional(rollbackFor = Exception.class)
    public int settleOrderPoints(Long orderId) {
        if (orderId == null) {
            return 0;
        }
        com.yunshan.user.entity.Order order = orderMapper.selectById(orderId);
        if (order == null) {
            log.warn("积分结算跳过：订单不存在 orderId={}", orderId);
            return 0;
        }
        int points = calcOrderPoints(order.getUserId(), order.getAmount());
        if (points <= 0) {
            return 0;
        }
        return earn(order.getUserId(), points, orderId, "下单获得积分");
    }

    /**
     * 扣积分（下单抵扣 / 兑换）。
     *
     * <p>顺序与 {@link #earn} 一致：先插流水占幂等位，再做余额 CAS。
     * 若 CAS 失败（余额不足）抛 {@link BusinessException}，事务回滚把流水一起撤掉 ——
     * 所以不会留下「流水说有这笔消耗、余额却没扣」的假账。
     *
     * <p>CAS 用的是 {@code UPDATE ... WHERE balance >= #{points}}：
     * 影响行数 0 就代表余额不够。绝不能「先读余额再判断」，
     * 两个并发请求会同时通过判断，各扣一次，余额变成负数。
     */
    @Transactional(rollbackFor = Exception.class)
    public int deduct(Long userId, int points, Long orderId, String remark) {
        requireUserId(userId);
        if (points <= 0) {
            return 0;
        }
        ensureAccount(userId);

        UserPointsLog record = new UserPointsLog();
        record.setUserId(userId);
        record.setChangeAmount(-points);
        record.setBalanceAfter(0);
        record.setType(UserPointsLog.TYPE_CONSUME);
        record.setOrderId(orderId);
        record.setRemark(remark == null ? "积分消耗" : remark);
        try {
            userPointsLogMapper.insert(record);
        } catch (DuplicateKeyException e) {
            log.info("该订单已扣过积分，本次跳过 userId={} orderId={} points={}", userId, orderId, points);
            return 0;
        }

        int rows = userPointsMapper.deductBalance(userId, points);
        if (rows != 1) {
            int balance = balanceOf(userId);
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "积分不足：需要 " + points + " 分，当前可用 " + balance + " 分，请减少抵扣或先攒积分");
        }
        fillBalanceAfter(record.getId(), userId);
        log.info("积分扣减 userId={} points={} orderId={}", userId, points, orderId);
        return points;
    }

    /**
     * 下单时用积分抵扣。
     *
     * <p>与 {@link #deduct} 是同一个动作，只是把「订单抵扣」这个场景固定下来，
     * 免得每个调用方各自去猜 type 与 remark 该填什么。语义上多一条：抵扣必须绑订单，
     * 没有 orderId 就无法在退款时精确扣回。
     */
    @Transactional(rollbackFor = Exception.class)
    public int usePoints(Long userId, int points, Long orderId) {
        if (orderId == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "积分抵扣必须关联订单，请刷新后重新下单");
        }
        return deduct(userId, points, orderId, "下单积分抵扣");
    }

    // ==================================================================
    // 四、算：得分 / 抵钱 / 最多可用
    // ==================================================================

    /**
     * 算这一单能得多少积分：金额 × 当前等级倍率，<b>向下取整</b>。
     *
     * <p>为什么向下取整：向上取整每单都会多给不到 1 分，乘以订单量就是一笔隐形支出，
     * 而且运营会问「为什么发出去的分比我算的多」。向下取整用户也能理解（不满 1 分不发）。
     *
     * <p>金额 ≤ 0 直接返回 0：全额抵扣的 0 元单不该产生积分，否则「抵 50% 拿满额积分」
     * 来回刷就能白拿券。
     *
     * <p>倍率取自 {@code member_level_rule.points_rate}，查不到时兜底 1.00 ——
     * 算积分是下单主链路的一环，绝不能因为运营把规则表删空而挂掉。
     */
    public int calcOrderPoints(Long userId, BigDecimal orderAmount) {
        if (orderAmount == null || orderAmount.compareTo(BigDecimal.ZERO) <= 0) {
            return 0;
        }
        int level = levelOf(userId);
        BigDecimal rate = memberLevelService.pointsRateOf(level);
        BigDecimal raw = orderAmount.multiply(rate);
        return raw.setScale(0, RoundingMode.DOWN).intValue();
    }

    /**
     * 算积分能抵多少钱：<b>100 积分 = 1 元</b>。
     *
     * <p>除数是常量 {@link #POINTS_PER_YUAN}，不做任何「按等级提高汇率」的花活 ——
     * 汇率一旦分等级，用户就算不清自己手里的分到底值多少，
     * 客服也没法用一句话解释。
     *
     * <p>结果保留两位（一定是精确的：整数除以 100 最多两位小数），
     * 走 {@link MoneyUtils#normalize} 保持全项目金额口径一致。
     */
    public BigDecimal calcPointsDeduct(int points) {
        if (points <= 0) {
            return MoneyUtils.zero();
        }
        BigDecimal amount = BigDecimal.valueOf(points)
                .divide(BigDecimal.valueOf(POINTS_PER_YUAN), 2, RoundingMode.DOWN);
        return MoneyUtils.normalize(amount);
    }

    /**
     * 这单最多能用多少积分。
     *
     * <p>两个上限取小：
     * <ol>
     *   <li><b>订单金额的 50%</b>：至少留一半真付。全额抵扣的 0 元单会绕过支付链路，
     *       退款时也没有金额基准可退；</li>
     *   <li><b>账户余额</b>：有多少只能用多少。</li>
     * </ol>
     *
     * <p>换算回来时用 {@code DOWN}：抵 50% 得到 2.505 元时只能换成 250 分（2.50 元），
     * 不能向上凑成 251 分（2.51 元，超过一半）。差的那 0.005 元本来也不存在。
     *
     * <p>返回值同时保证「换成钱不会超过订单金额的 50%」与「不会超过余额」，
     * 前端直接拿它当滑块上限即可，不必自己再算一遍。
     */
    public int calcMaxUsablePoints(Long userId, BigDecimal orderAmount) {
        if (orderAmount == null || orderAmount.compareTo(BigDecimal.ZERO) <= 0) {
            return 0;
        }
        BigDecimal capAmount = orderAmount.multiply(MAX_DEDUCT_RATIO).setScale(2, RoundingMode.DOWN);
        int capPoints = capAmount.multiply(BigDecimal.valueOf(POINTS_PER_YUAN))
                .setScale(0, RoundingMode.DOWN).intValue();
        int balance = balanceOf(userId);
        return Math.min(capPoints, Math.max(balance, 0));
    }

    /**
     * 兼容签名：历史上有人写成 {@code (userId, orderAmount, userId2)}（第二个 id 是笔误）。
     *
     * <p>保留这个重载是为了不让已经按旧签名写好的调用方编译失败；
     * 第二个 id 与第一个必须一致，否则说明调用方传错了参数，直接拒绝比静默忽略安全。
     */
    @Deprecated
    public int calcMaxUsablePoints(Long userId, BigDecimal orderAmount, Long userId2) {
        if (userId2 != null && !userId2.equals(userId)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "两个用户 id 不一致（" + userId + " / " + userId2 + "），请只用第一个参数");
        }
        return calcMaxUsablePoints(userId, orderAmount);
    }

    // ==================================================================
    // 五、退款扣回
    // ==================================================================

    /**
     * 订单退款时扣回本单获得的积分。
     *
     * <p>规则与理由：
     * <ul>
     *   <li><b>只扣「下单获得」那一条（type=1）</b>，不去碰用户后来攒的分；</li>
     *   <li><b>不扣成负数</b>：用户可能已经把分换了券。按「有多少扣多少」处理，
     *       差额系统兜底 —— 这是行业通行做法，也好过让余额变成负数、
     *       导致后续所有积分操作都要处理异常态；</li>
     *   <li><b>幂等</b>：写一条 type=3 的流水，{@code uk_points_order_type(order_id, 3)}
     *       保证同一单只扣回一次。重复退款请求会撞索引，安静返回。</li>
     * </ul>
     *
     * <p>先用 {@code SELECT ... FOR UPDATE} 锁住账户行再算「实际扣多少」，
     * 这样锁持有到事务提交，中间没有别的写能插进来 —— 与「先查后改」的空窗问题不同，
     * 这是数据库行锁提供的原子性。
     *
     * @return 实际扣回的积分数（可能小于本单得分，因为余额不够）
     */
    @Transactional(rollbackFor = Exception.class)
    public int refundPoints(Long userId, Long orderId) {
        requireUserId(userId);
        if (orderId == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "退款扣回必须指定订单");
        }
        UserPointsLog earned = userPointsLogMapper.selectByOrderAndType(orderId, UserPointsLog.TYPE_EARN);
        if (earned == null || earned.getChangeAmount() == null || earned.getChangeAmount() <= 0) {
            // 这单本来就没发过分（0 元单 / 未支付），退款也就没有可扣的
            log.info("订单未发放过积分，无需扣回 orderId={}", orderId);
            return 0;
        }
        ensureAccount(userId);
        Integer balance = userPointsMapper.lockBalance(userId);
        if (balance == null) {
            return 0;
        }
        int actual = Math.min(earned.getChangeAmount(), Math.max(balance, 0));

        UserPointsLog record = new UserPointsLog();
        record.setUserId(userId);
        record.setChangeAmount(-actual);
        record.setBalanceAfter(0);
        record.setType(UserPointsLog.TYPE_REFUND);
        record.setOrderId(orderId);
        record.setRemark(actual < earned.getChangeAmount()
                ? "订单退款扣回积分（本单得 " + earned.getChangeAmount() + " 分，余额不足只扣 " + actual + " 分）"
                : "订单退款扣回积分");
        try {
            userPointsLogMapper.insert(record);
        } catch (DuplicateKeyException e) {
            log.info("该订单积分已扣回过，本次跳过 orderId={}", orderId);
            return 0;
        }

        if (actual > 0) {
            // clamped 版本保证 balance 不会变负，即使上面算完到写之间发生了别的消耗
            userPointsMapper.deductBalanceClamped(userId, actual);
            fillBalanceAfter(record.getId(), userId);
        }
        log.info("退款扣回积分 userId={} orderId={} 得分={} 实扣={}",
                userId, orderId, earned.getChangeAmount(), actual);
        return actual;
    }

    // ==================================================================
    // 六、后台手动调整
    // ==================================================================
    /**
     * 管理员手动调整积分（正数补偿 / 负数处罚）。
     *
     * <p>为什么用 delta：调整是「加 50 分补偿」这样的相对动作。用绝对值会把并发写入
     * 变成覆盖 —— 运营填 100 时不知道用户刚又赚了 20，一保存就把那 20 抹掉了。
     *
     * <p>调整也写流水（type=4），且必须带 reason：积分能直接换钱，
     * 没有理由的调整等于一张没有凭证的账，客服事后无从解释。
     *
     * @return 调整后余额
     */
    @Transactional(rollbackFor = Exception.class)
    public int adjust(Long userId, int delta, String reason) {
        requireUserId(userId);
        if (delta == 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "调整值不能为 0，加分为正、扣分为负");
        }
        String finalReason = (reason == null || reason.trim().isEmpty())
                ? "管理员手动调整" : reason.trim();
        ensureAccount(userId);

        UserPointsLog record = new UserPointsLog();
        record.setUserId(userId);
        record.setChangeAmount(delta);
        record.setBalanceAfter(0);
        record.setType(UserPointsLog.TYPE_ADJUST);
        record.setOrderId(null);   // 必须 null，不能是 0 或空串：唯一索引只允许多个 NULL
        record.setRemark(finalReason);
        userPointsLogMapper.insert(record);

        if (delta > 0) {
            if (userPointsMapper.addBalance(userId, delta) != 1) {
                throw new BusinessException(ErrorCode.SERVER_ERROR, "积分调整失败，请稍后重试");
            }
            // 加分可能升级，顺手重算
            memberLevelService.recalcLevel(userId);
        } else {
            int rows = userPointsMapper.deductBalance(userId, -delta);
            if (rows != 1) {
                // 事务回滚会把上面那条流水一起撤掉，不留假账
                throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                        "扣减失败：该会员当前只有 " + balanceOf(userId) + " 分，不能扣 " + (-delta) + " 分");
            }
        }
        fillBalanceAfter(record.getId(), userId);
        log.info("管理员调整积分 userId={} delta={} reason={}", userId, delta, finalReason);
        return balanceOf(userId);
    }

    // ==================================================================
    // 七、流水查询
    // ==================================================================
    /**
     * 流水列表（最近 limit 条）。
     *
     * <p>这里用 limit 而不是游标分页：积分流水的量级是「每人几十条」，
     * 用户看的是最近几笔；真要导出对账走后台的按用户查询，不在顾客端做。
     * limit 被夹在 1–100，防止有人传 {@code limit=999999} 把库拖垮。
     */
    public List<PointsLogVO> listLogs(Long userId, int limit) {
        requireUserId(userId);
        int size = normalizeLimit(limit);
        List<UserPointsLog> rows = userPointsLogMapper.selectRecent(userId, size);
        List<PointsLogVO> result = new ArrayList<>(rows.size());
        for (UserPointsLog row : rows) {
            result.add(toLogVO(row));
        }
        return result;
    }

    // ==================================================================
    // 八、后台统计
    // ==================================================================

    /**
     * 全局会员统计：各等级人数、会员总数、积分发放总量、消耗总量、当前存量。
     *
     * <p>口径说明（对账时最容易被问到的三点）：
     * <ul>
     *   <li><b>发放总量</b> = 流水里 type=1 与 type=4(正) 的绝对值之和？
     *       不是，这里取 type=1 的绝对值合计加上 type=4 的净额 ——
     *       兑换消耗(type=2)不计入发放，否则「发得多」会被兑换行为拉动；</li>
     *   <li><b>消耗总量</b> = type=2 的绝对值合计（抵扣 + 兑换）；退款扣回(type=3)
     *       属于「回收」而非「消耗」，单独作为一项返回，不和消耗混在一起；</li>
     *   <li><b>当前存量</b> = 所有用户 balance 之和，它必须等于
     *       「发放 - 消耗 - 扣回」的净额，这是对账等式。</li>
     * </ul>
     */
    public Map<String, Object> stats() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("memberCount", userPointsMapper.countMembers());
        result.put("pointsBalance", userPointsMapper.sumBalance());
        result.put("pointsEarned", userPointsLogMapper.sumAbsByType(UserPointsLog.TYPE_EARN));
        result.put("pointsConsumed", userPointsLogMapper.sumAbsByType(UserPointsLog.TYPE_CONSUME));
        result.put("pointsRefunded", userPointsLogMapper.sumAbsByType(UserPointsLog.TYPE_REFUND));
        result.put("pointsEarnedToday", userPointsLogMapper.sumAbsByTypeToday(UserPointsLog.TYPE_EARN));
        result.put("pointsConsumedToday", userPointsLogMapper.sumAbsByTypeToday(UserPointsLog.TYPE_CONSUME));

        List<Map<String, Object>> rows = userPointsMapper.countGroupByLevel();
        Map<Integer, Long> byLevel = new LinkedHashMap<>();
        if (rows != null) {
            for (Map<String, Object> row : rows) {
                Object level = row.get("level");
                Object count = row.get("memberCount");
                if (level instanceof Number && count instanceof Number) {
                    byLevel.put(((Number) level).intValue(), ((Number) count).longValue());
                }
            }
        }
        // 按档位固定顺序输出，缺失档位补 0：前端画柱状图不用自己兜底
        List<Map<String, Object>> levelDistribution = new ArrayList<>();
        for (com.yunshan.member.entity.MemberLevelRule rule : memberLevelService.snapshot()) {
            Map<String, Object> slice = new LinkedHashMap<>();
            slice.put("level", rule.getLevel());
            slice.put("levelName", rule.getName());
            slice.put("memberCount", byLevel.getOrDefault(rule.getLevel(), 0L));
            levelDistribution.add(slice);
        }
        result.put("levelDistribution", levelDistribution);
        return result;
    }

    // ==================================================================
    // 内部工具
    // ==================================================================

    /**
     * 回填流水的 balance_after。
     *
     * <p>为什么不「先算好再插」：插入必须发生在余额变动之前（那是幂等闸门），
     * 而变动后余额只有变动之后才知道。所以留了占位 + 回填这两步。
     * 回填在同一个事务里，失败会整体回滚，不会留下 balance_after = 0 的假流水。
     */
    private void fillBalanceAfter(Long logId, Long userId) {
        int balance = balanceOf(userId);
        userPointsLogMapper.fillBalanceAfter(logId, balance);
    }

    private int levelOf(Long userId) {
        UserPoints account = userPointsMapper.selectByUserId(userId);
        if (account == null || account.getLevel() == null) {
            return 1;
        }
        return account.getLevel();
    }

    /**
     * 组装账户总览（含下一等级、差多少分、进度百分比）。
     *
     * <p>公开是因为商家端会员列表要批量组装同一个结构 —— 进度算法只能有一份，
     * 让商家端自己再算一遍，迟早会出现「小程序说差 750 分、商家后台说差 700 分」。
     */
    public PointsAccountVO buildAccountVO(UserPoints account) {
        return buildAccountVO(account, memberLevelService.snapshot());
    }

    /**
     * 同上，但档位由调用方传入。
     *
     * <p>给批量场景用：商家端列 50 个会员时，档位查一次就够，
     * 不必每个人都查一遍 5 行规则（N+1）。
     */
    public PointsAccountVO buildAccountVO(UserPoints account,
                                          List<com.yunshan.member.entity.MemberLevelRule> rules) {
        int balance = account.getBalance() == null ? 0 : account.getBalance();
        int totalEarned = account.getTotalEarned() == null ? 0 : account.getTotalEarned();
        int level = account.getLevel() == null ? 1 : account.getLevel();

        PointsAccountVO vo = new PointsAccountVO();
        vo.setUserId(account.getUserId());
        vo.setBalance(balance);
        vo.setTotalEarned(totalEarned);
        vo.setLevel(level);

        int currentMin = 0;
        int nextMin = -1;
        com.yunshan.member.entity.MemberLevelRule next = null;
        for (com.yunshan.member.entity.MemberLevelRule rule : rules) {
            if (rule.getLevel() != null && rule.getLevel() == level) {
                vo.setLevelName(rule.getName());
                vo.setLevelIcon(rule.getIcon());
                vo.setPointsRate(rule.getPointsRate());
                vo.setDiscountRate(rule.getDiscountRate());
                vo.setBenefitText(rule.getBenefits());
                currentMin = rule.getMinPoints() == null ? 0 : rule.getMinPoints();
            } else if (rule.getLevel() != null && rule.getLevel() > level && next == null) {
                next = rule;
                nextMin = rule.getMinPoints() == null ? 0 : rule.getMinPoints();
            }
        }
        if (vo.getLevelName() == null) {
            // 等级在规则表里查不到（运营删过档位）：退回兜底值，不让页面空着
            vo.setLevelName("等级" + level);
            vo.setPointsRate(memberLevelService.pointsRateOf(level));
            vo.setDiscountRate(memberLevelService.discountRateOf(level));
        }

        if (next == null) {
            // 已是最高档：没有「下一级」，进度固定 100
            vo.setNextLevel(null);
            vo.setNextLevelName(null);
            vo.setPointsToNextLevel(0);
            vo.setLevelProgress(100);
        } else {
            vo.setNextLevel(next.getLevel());
            vo.setNextLevelName(next.getName());
            int gap = Math.max(nextMin - totalEarned, 0);
            vo.setPointsToNextLevel(gap);
            // 进度以「当前档门槛 → 下一档门槛」这一段为分母，
            // 而不是从 0 算起：否则黄金用户看到 40% 会以为自己连白银都没到
            int span = Math.max(nextMin - currentMin, 1);
            int done = Math.min(Math.max(totalEarned - currentMin, 0), span);
            vo.setLevelProgress(done * 100 / span);
        }
        return vo;
    }

    private PointsLogVO toLogVO(UserPointsLog row) {
        PointsLogVO vo = new PointsLogVO();
        vo.setId(row.getId());
        vo.setChangeAmount(row.getChangeAmount());
        vo.setBalanceAfter(row.getBalanceAfter());
        vo.setType(row.getType());
        vo.setTypeText(UserPointsLog.typeText(row.getType()));
        vo.setOrderId(row.getOrderId());
        vo.setRemark(row.getRemark());
        vo.setCreateTime(row.getCreateTime());
        return vo;
    }

    private int normalizeLimit(int limit) {
        if (limit <= 0) {
            return DEFAULT_LOG_LIMIT;
        }
        return Math.min(limit, MAX_LOG_LIMIT);
    }

    private void requireUserId(Long userId) {
        if (userId == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "登录状态已失效，请重新登录");
        }
    }
}
