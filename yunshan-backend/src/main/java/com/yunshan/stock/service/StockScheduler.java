package com.yunshan.stock.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

/**
 * 库存归档：每天凌晨 4 点清理 {@code dish_stock} 里 30 天前的行，避免表无限增长。
 *
 * <p><b>为什么是凌晨 4 点</b>：餐饮的营业高峰在 11:00-13:00 与 17:00-20:00，
 * 凌晨 4 点是全店唯一确定没人下单、没人改库存的时刻。选 2 点或 3 点都可能撞上
 * 夜宵档收尾（有些店营业到 2 点），而 4 点连收尾盘点都结束了。
 *
 * <p><b>为什么清理而不是分区或拆表</b>：这是课程设计规模的数据量（一天几百行），
 * 分区表与归档表的运维成本远高于收益。真要上量，改成按月分区或迁到统计表，
 * 那时改这个类就够了——所有归档入口只有 {@link DishStockService#archiveOlderThan} 一个。
 *
 * <p><b>失败不重试也不抛给上层</b>：定时任务抛异常只会让 Spring 记一条日志，
 * 没人会看到。这里自己 catch 并 log.error，明天凌晨还有下一次机会——
 * 归档是「少做一天不影响业务」的任务，不值得为它引入重试队列。
 */
@Component
public class StockScheduler {

    private static final Logger log = LoggerFactory.getLogger(StockScheduler.class);

    /** 归档保留天数：30 天。 */
    private static final int KEEP_DAYS = DishStockService.ARCHIVE_KEEP_DAYS;

    /**
     * 每批删除行数。
     * <p>500 是权衡值：太小（如 50）会让循环次数过多、每条 DELETE 都带事务开销；
     * 太大（如 5000）单次持锁时间变长，商家的库存写入可能排队到超时。
     */
    private static final int BATCH_SIZE = 500;

    private final DishStockService dishStockService;

    public StockScheduler(DishStockService dishStockService) {
        this.dishStockService = dishStockService;
    }

    /**
     * 每天 04:00 执行归档。
     *
     * <p>cron 用 {@code yunshan.stock.archive-cron} 覆盖，默认 {@code 0 0 4 * * ?}。
     * 放在配置里是因为要能改成一个「立刻触发」的表达式来验证任务真的会跑，
     * 而生产与本地开发都用默认值。
     *
     * <p>{@code zone} 显式写 Asia/Shanghai：容器默认时区常是 UTC，
     * 那样「凌晨 4 点」会变成北京时间中午 12 点，在营业高峰删数据。
     */
    @Scheduled(cron = "${yunshan.stock.archive-cron:0 0 4 * * ?}", zone = "Asia/Shanghai")
    public void archive() {
        try {
            LocalDate before = LocalDate.now().minusDays(KEEP_DAYS);
            int stocks = dishStockService.archiveOlderThan(before, BATCH_SIZE);
            log.info("库存归档任务完成 截止={} 删除库存 {} 行", before, stocks);
        } catch (Exception e) {
            // 归档失败不影响任何在线业务；明天还有下一次
            log.error("库存归档任务失败，将在明日 04:00 重试", e);
        }
    }
}
