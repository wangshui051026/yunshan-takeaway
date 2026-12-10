package com.yunshan.member.service;

import com.yunshan.member.mapper.UserPointsMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 积分发放补偿任务：把「已支付却没发积分」的订单补上。
 *
 * <p><b>为什么必须有这个任务</b>：积分发放挂在支付成功之后，而支付回调可能因为
 * 进程重启、数据库瞬时不可用、事务顺序等原因漏发。漏发对用户是「明明付了钱却没积分」，
 * 客服无法自证，只能人工补 —— 所以需要一个能自愈的兜底。
 *
 * <p><b>为什么用「扫描 + 幂等发放」而不是「事件重放」</b>：
 * {@code earn} 的幂等由 {@code uk_points_order_type(order_id, type)} 保证，
 * 所以扫到一张已发过分的订单最多是白跑一次（撞唯一索引后返回 0），不会重复发放。
 * 反过来，如果依赖事件队列，队列丢消息的那一笔就永远补不回来了。
 *
 * <p><b>为什么只扫最近 N 天</b>：翻历史账的风险远大于收益 —— 三个月前的订单
 * 可能已经走过人工补偿，自动补发会造成重复。默认 7 天，可用配置覆盖。
 *
 * <p><b>与 {@link MemberLevelScheduler} 分开</b>：一个是「补发遗漏」，一个是
 * 「按新规则重算等级」，失败原因与处理方式完全不同，混在一个类里会让人
 * 看到一条 error 日志时分不清是哪件事坏了。
 */
@Component
public class PointsSettleScheduler {

    private static final Logger log = LoggerFactory.getLogger(PointsSettleScheduler.class);

    /** 单批处理上限：一批太多会长时间占着连接，分多次扫更稳。 */
    private static final int BATCH_LIMIT = 200;

    private final PointsService pointsService;
    private final UserPointsMapper userPointsMapper;

    /** 回溯天数：只补最近这几天的漏发。 */
    @Value("${yunshan.points.settle-days:7}")
    private int settleDays = 7;

    public PointsSettleScheduler(PointsService pointsService, UserPointsMapper userPointsMapper) {
        this.pointsService = pointsService;
        this.userPointsMapper = userPointsMapper;
    }

    /**
     * 每 60 秒扫一次漏发。
     *
     * <p><b>为什么是轮询而不是支付回调直接发</b>：订单/支付模块在本模块的改动范围之外，
     * 它暴露的扩展点 {@code OrderDiscountProvider} 只在<b>下单</b>时触发（那时还没付钱，
     * 发了分等于给未支付订单白送），没有「支付成功」的钩子可挂。
     * 所以用「扫已支付订单 → 幂等补发」这一条路径同时承担「正常发放」与「漏发补偿」两个职责：
     * 60 秒的延迟对用户几乎无感（积分在下单后一分钟内到账），
     * 而路径只有一条，不会出现「回调发了、任务也发了」的双写风险。
     *
     * <p>等支付模块将来提供 afterPay 钩子时，把它接到 {@link PointsService#settleOrderPoints}
     * 即可做到实时，本任务继续作为兜底 —— 两边幂等，重复调用不会多发。
     *
     * <p>启动后 30 秒先跑一次：避免刚部署完的头一分钟里，已支付的单要等满一个周期。
     */
    @Scheduled(initialDelayString = "${yunshan.points.settle-initial-delay-ms:30000}",
            fixedDelayString = "${yunshan.points.settle-interval-ms:60000}")
    public void settleMissingPoints() {
        List<Long> orderIds = userPointsMapper.selectPaidOrdersWithoutPoints(settleDays, BATCH_LIMIT);
        if (orderIds == null || orderIds.isEmpty()) {
            return;
        }
        int settled = 0;
        int granted = 0;
        for (Long orderId : orderIds) {
            try {
                int points = pointsService.settleOrderPoints(orderId);
                settled++;
                granted += points;
            } catch (Exception e) {
                // 单笔失败不影响其余：否则「每天都从同一笔坏单开始」，后面的永远补不上
                log.error("积分补发失败 orderId={}", orderId, e);
            }
        }
        log.info("积分补发完成 扫描={} 处理={} 发放合计={}", orderIds.size(), settled, granted);
    }
}
