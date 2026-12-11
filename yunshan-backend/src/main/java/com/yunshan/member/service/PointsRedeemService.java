package com.yunshan.member.service;

import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.common.util.MoneyUtils;
import com.yunshan.member.entity.UserPointsLog;
import com.yunshan.member.vo.PointsRedeemOptionVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 积分兑换：用积分数换固定面额的优惠券。
 *
 * <p><b>为什么兑换项是代码里的常量清单，而不是一张表</b>：
 * 一期只有「积分换券」一种形态，建表就要配后台 CRUD、上下架、库存扣减，
 * 全是这个阶段用不上的东西。用一份有序常量清单，加档位改一行数组即可；
 * 将来商品化再迁表，前端接口形状（id/名称/所需积分/面额/门槛）不用变。
 *
 * <p><b>兑换比例固定 100 积分 = 1 元</b>（与 {@code PointsService.POINTS_PER_YUAN} 同源）。
 * 这里刻意不做「多换打折」（比如 5000 分换 55 元券）：比例一旦不统一，
 * 用户就没法口算自己手里的分值多少，客服也解释不清。想给会员更多好处，
 * 应该抬积分倍率（等级权益），而不是偷偷改兑换汇率。
 *
 * <p><b>执行顺序：先扣分，再发券，同一个事务。</b>
 * 反过来（先发券后扣分）会出现「券发出去了但积分不够扣」的白送；
 * 而先扣分时，如果发券失败，事务回滚会把扣的分一起退回 ——
 * 用户看到的错误提示里明确写了「积分没有被扣掉」，这就是靠这个顺序保证的。
 */
@Service
public class PointsRedeemService {

    private static final Logger log = LoggerFactory.getLogger(PointsRedeemService.class);

    /**
     * 可兑换档位（顺序即展示顺序）。
     *
     * <p>三档的设计意图：最小档 500 分（约 5 单）让新用户很快摸到第一次兑换，
     * 中间档 1000 分是主力，最大档 2000 分给高等级用户一个「一口气用掉」的选择。
     * 门槛随着面额升高而提高，是为了让大额券真正被用在高客单上。
     */
    private static final List<Option> OPTIONS;

    static {
        List<Option> options = new ArrayList<>();
        // id, 名称, 所需积分, 面额(元), 门槛(元), 说明
        options.add(new Option(1L, "5 元无门槛券", 500, "5.00", "0.00",
                "500 积分兑换，下单立减 5 元，无使用门槛"));
        options.add(new Option(2L, "10 元满减券", 1000, "10.00", "50.00",
                "1000 积分兑换，订单满 50 元可用"));
        options.add(new Option(3L, "20 元满减券", 2000, "20.00", "100.00",
                "2000 积分兑换，订单满 100 元可用"));
        OPTIONS = Collections.unmodifiableList(options);
    }

    private final PointsService pointsService;
    private final ObjectProvider<PointsCouponGateway> gatewayProvider;
    private final PlaceholderPointsCouponGateway placeholderGateway;

    public PointsRedeemService(PointsService pointsService,
                               ObjectProvider<PointsCouponGateway> gatewayProvider,
                               PlaceholderPointsCouponGateway placeholderGateway) {
        this.pointsService = pointsService;
        this.gatewayProvider = gatewayProvider;
        this.placeholderGateway = placeholderGateway;
    }

    /**
     * 选出真正的发券实现。
     *
     * <p><b>为什么用 {@code ObjectProvider} 而不是直接注入 {@code PointsCouponGateway}</b>：
     * 积分模块与优惠券模块是并行开发的。优惠券模块落地后会注册自己的实现，
     * 那时容器里就有两个实现（真实 + 占位），直接按类型注入会变成
     * {@code NoUniqueBeanDefinitionException} —— 应用起不来。
     *
     * <p>选择规则：<b>只要存在一个非占位实现就用它</b>，否则退回占位实现
     * （由它在兑换时报出「功能未开通」）。这样两边都可以独立提交、独立编译，
     * 合并后自动接上，不需要谁去删代码。
     */
    private PointsCouponGateway activeGateway() {
        java.util.Iterator<PointsCouponGateway> it = gatewayProvider.iterator();
        while (it.hasNext()) {
            PointsCouponGateway candidate = it.next();
            if (!(candidate instanceof PlaceholderPointsCouponGateway)) {
                return candidate;
            }
        }
        return placeholderGateway;
    }

    /**
     * 可兑换项列表。
     *
     * <p>带 {@code affordable} 标记（当前用户余额够不够）：前端据此把不够的项置灰，
     * 而不是让用户点进去再被拒一次。这个判断放在后端是为了让「够不够」只有一个口径 ——
     * 前端自己拿余额和所需积分比较，加减规则一变就又对不上了。
     */
    public List<PointsRedeemOptionVO> listOptions(Long userId) {
        int balance = userId == null ? 0 : pointsService.balanceOf(userId);
        List<PointsRedeemOptionVO> result = new ArrayList<>(OPTIONS.size());
        for (Option option : OPTIONS) {
            PointsRedeemOptionVO vo = new PointsRedeemOptionVO();
            vo.setId(option.id);
            vo.setName(option.name);
            vo.setPointsCost(option.pointsCost);
            vo.setCouponAmount(MoneyUtils.normalize(new BigDecimal(option.couponAmount)));
            vo.setThreshold(MoneyUtils.normalize(new BigDecimal(option.threshold)));
            vo.setDescription(option.description);
            vo.setAffordable(balance >= option.pointsCost);
            result.add(vo);
        }
        return result;
    }

    /** 不带用户上下文的档位列表（后台配置页看「有哪些档位」用）。 */
    public List<PointsRedeemOptionVO> listOptions() {
        return listOptions(null);
    }

    /**
     * 执行兑换：扣积分 + 调优惠券模块发券。
     *
     * <p>四步，顺序不能换：
     * <ol>
     *   <li>校验档位存在（不存在说明前端拿了过期配置，让用户刷新）；</li>
     *   <li>扣积分（走 {@link PointsService#deduct}，内部是 CAS，余额不足会抛错）；</li>
     *   <li>调 {@link PointsCouponGateway#issue} 发券；</li>
     *   <li>发券失败 → 异常冒泡 → 事务回滚 → 刚才扣的分自动退回。</li>
     * </ol>
     *
     * <p><b>这里为什么不自己做幂等</b>：兑换是一次用户主动点击，重复提交的窗口极小，
     * 而且扣分本身有 CAS 保护（余额不够就扣不动），不会出现「重复兑换白拿两张券」。
     * 真要防连点，该在前端按钮上加 disabled，或在网关里用 requestId 去重 ——
     * 在积分流水上硬凑一个假 orderId 反而会污染对账口径。
     */
    @Transactional(rollbackFor = Exception.class)
    public Long redeem(Long userId, Long optionId) {
        if (userId == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "登录状态已失效，请重新登录");
        }
        Option option = findOption(optionId);
        if (option == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "兑换项不存在，请刷新页面后重试");
        }

        int balance = pointsService.balanceOf(userId);
        if (balance < option.pointsCost) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "积分不足：兑换「" + option.name + "」需要 " + option.pointsCost
                            + " 分，当前可用 " + balance + " 分");
        }

        // ① 先扣分：orderId 传 null（兑换不关联订单），type=2 消耗
        pointsService.deduct(userId, option.pointsCost, null,
                "积分兑换：" + option.name);

        // ② 再发券：失败会抛异常，事务回滚把①扣的分退回
        Long couponId;
        try {
            couponId = activeGateway().issue(userId,
                    new BigDecimal(option.couponAmount),
                    new BigDecimal(option.threshold),
                    option.name,
                    option.description);
        } catch (UnsupportedOperationException e) {
            // 占位实现（优惠券模块尚未接入）抛的就是这个。翻译成用户能看懂的话，
            // 并让事务回滚把积分退回 —— 用户不该为「功能还没上线」白丢积分。
            log.warn("积分兑换失败：发券网关尚无真实实现 userId={} option={}", userId, option.name);
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "积分兑换功能尚未开通（优惠券模块还在接入中），你的积分没有被扣掉，"
                            + "请稍后再试或联系客服");
        }

        log.info("积分兑换成功 userId={} option={} 扣分={} couponId={}",
                userId, option.name, option.pointsCost, couponId);
        return couponId;
    }

    /** 按 id 找档位；找不到返回 null（由调用方决定报什么错）。 */
    private Option findOption(Long optionId) {
        if (optionId == null) {
            return null;
        }
        for (Option option : OPTIONS) {
            if (option.id.equals(optionId)) {
                return option;
            }
        }
        return null;
    }

    /** 档位常量载体（字段都是不可变的，所以不需要 getter 也安全）。 */
    private static final class Option {
        private final Long id;
        private final String name;
        private final int pointsCost;
        private final String couponAmount;
        private final String threshold;
        private final String description;

        private Option(Long id, String name, int pointsCost, String couponAmount,
                       String threshold, String description) {
            this.id = id;
            this.name = name;
            this.pointsCost = pointsCost;
            this.couponAmount = couponAmount;
            this.threshold = threshold;
            this.description = description;
        }
    }

    /** 供测试与后台展示：某档位需要的积分（避免测试里硬编码 500/1000/2000 三处）。 */
    public int pointsCostOf(Long optionId) {
        Option option = findOption(optionId);
        if (option == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "兑换项不存在，请刷新页面后重试");
        }
        return option.pointsCost;
    }

    /** 流水类型提示：兑换走的是「消耗」，与下单抵扣同一个 type，对账时按 remark 区分。 */
    public static int redeemLogType() {
        return UserPointsLog.TYPE_CONSUME;
    }
}
