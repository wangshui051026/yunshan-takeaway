package com.yunshan.delivery.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 配送派单补偿任务：每 2 分钟扫一次「已建任务但 5 分钟还没派出去」的单，尝试自动派单。
 *
 * <p><b>为什么需要这个补偿</b>：支付成功那一瞬间会自动建任务并尝试派单，
 * 但那次尝试可能失败 —— 全店骑手都在忙、或者刚好卡在事务里。失败了不能就这么放着：
 * 顾客付了钱、商家接不了单、骑手也不知道有这单。定时补偿是「再试一次」的兜底。
 *
 * <p><b>为什么是 5 分钟不是 1 分钟</b>：刚支付完 1 分钟内的单，正常流程已经派了；
 * 立刻重扫只会重复劳动，还会在日志里刷一堆「跳过」。5 分钟是个折中：
 * 足够让正常流程走完，又短到不至于让顾客等太久。
 *
 * <p><b>为什么每 2 分钟而不是每分钟</b>：这个任务要连扫全表待派单，
 * 再对每单跑一次「挑骑手 + 改任务 + 改骑手」的事务。每分钟跑对本地单机是没问题的，
 * 但派单本身是抢锁的操作，扫得太勤只会让并发窗口变多而不是变少。
 * 2 分钟对「5 分钟还没派」这个前提完全够用。
 *
 * <p><b>业务逻辑全在 Service 里</b>，这里只负责触发与日志 ——
 * 这样 {@code autoAssignTimeoutPending} 能被测试直接调用，不用等 cron。
 */
@Component
public class DeliveryScheduler {

    private static final Logger log = LoggerFactory.getLogger(DeliveryScheduler.class);

    /** 多久没派出去就算「超时」，交给补偿任务再试一次（分钟）。 */
    private static final int TIMEOUT_MINUTES = 5;

    /** 一轮最多处理多少单：防止某次积压几百单时把定时线程占住几分钟。 */
    private static final int BATCH_LIMIT = 50;

    private final DeliveryService deliveryService;

    public DeliveryScheduler(DeliveryService deliveryService) {
        this.deliveryService = deliveryService;
    }

    /**
     * 每 2 分钟的第 0 秒执行。
     *
     * <p>整个方法不抛异常：定时任务抛出去只会被 Spring 记一条 error，
     * 下一轮照样跑，但日志里的人完全看不出「是哪一步炸了」。
     * 这里自己兜住并打全上下文。
     */
    @Scheduled(cron = "0 */2 * * * ?")
    public void autoAssignTimeoutOrders() {
        try {
            int assigned = deliveryService.autoAssignTimeoutPending(TIMEOUT_MINUTES, BATCH_LIMIT);
            if (assigned > 0) {
                log.info("配送补偿派单完成：成功 {} 单（阈值 {} 分钟）", assigned, TIMEOUT_MINUTES);
            }
        } catch (Exception e) {
            log.error("配送补偿派单任务异常", e);
        }
    }
}
