package com.yunshan.finance.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

/**
 * 每天凌晨 1 点自动生成昨天的日对账。
 *
 * <h3>为什么是 1 点、为什么生成「昨天」</h3>
 * <p>0 点刚过时，跨零点的订单、支付回调、退款还在陆续落库（顾客 23:59 下单、00:00 支付），
 * 立刻对账必然少一笔钱。留一小时缓冲，让属昨天的尾巴跑完。
 *
 * <p>生成的是<b>昨天</b>而不是今天：今天还没过完，对出来的数没有意义。
 *
 * <h3>为什么这里不复算最近 N 天</h3>
 * <p>「补算历史」是一个需要人决定范围的操作（补哪几天？封账的要不要跳？）。
 * 放进定时任务会让它每天早上偷偷改一批历史数据，出了问题没人知道是哪天开始错的。
 * 需要补算时，走 {@code POST /api/admin/finance/reconciliation/{date}/lock} 之前的
 * 「生成」接口，人工指定日期——每一步都有痕迹。
 *
 * <h3>失败为什么只记日志不重试</h3>
 * <p>单机定时任务没有可靠的重试语义（进程挂了重试就丢了）。
 * 一次失败的具体后果是「昨天没有对账行」，这个状态是<b>可见且可修</b>的：
 * 后台对账列表里那天是空的，点一下生成就补上了。
 * 加重试反而会掩盖问题——真正的故障（库挂了、表结构变了）重试一百次也没用。
 * 所以这里只保证<b>日志里有根因</b>，不吞异常、不静默失败。
 */
@Component
public class FinanceScheduler {

    private static final Logger log = LoggerFactory.getLogger(FinanceScheduler.class);

    private final ReconciliationService reconciliationService;

    public FinanceScheduler(ReconciliationService reconciliationService) {
        this.reconciliationService = reconciliationService;
    }

    /**
     * 每日 01:00 生成昨天的对账。
     *
     * <p>cron 用 {@code 0 0 1 * * ?}：秒 分 时 —— 1 点 0 分 0 秒。
     * 时区跟随 JVM（项目统一 Asia/Shanghai，见 {@code application.yml} 的 jackson.time-zone），
     * 不写死 {@code zone} 参数，避免容器时区与业务时区不一致时出现「今天对的是前天」。
     */
    @Scheduled(cron = "0 0 1 * * ?")
    public void buildYesterday() {
        LocalDate yesterday = LocalDate.now().minusDays(1);
        long start = System.currentTimeMillis();
        try {
            reconciliationService.buildDaily(yesterday);
            log.info("定时对账完成 bizDate={} 耗时={}ms", yesterday, System.currentTimeMillis() - start);
        } catch (Exception e) {
            // 已封账也会走到这里（buildDaily 抛 BusinessException）。
            // 封账说明这天早就对过且确认了，不是错误，只是"不需要再做一次"。
            log.warn("定时对账未完成 bizDate={} 耗时={}ms 原因={}。"
                            + "如为已封账可忽略；否则请到后台手动生成这一天的对账",
                    yesterday, System.currentTimeMillis() - start, e.getMessage(), e);
        }
    }
}
