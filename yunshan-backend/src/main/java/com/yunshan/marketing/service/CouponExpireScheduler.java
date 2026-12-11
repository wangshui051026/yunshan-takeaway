package com.yunshan.marketing.service;

import com.yunshan.marketing.mapper.CouponMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 券过期任务：每天凌晨 3 点把「未使用但已过期」的券标成已过期。
 *
 * <p><b>为什么必须有这个任务</b>：券包里状态为「未使用」的券，顾客是能看到「去使用」按钮的。
 * 到期之后如果状态不改，那个按钮还在，顾客点下去才报错——这是最差的一种体验。
 * 定时任务让状态在到期后的第一个夜里收敛，第二天打开券包就是「已过期」。
 *
 * <p><b>为什么定在凌晨 3 点</b>：外卖的高峰是午晚两市（11:00–13:00、17:00–19:00）。
 * 凌晨 3 点既不在营业时段，也避开了所有定时对账（`daily_reconciliation` 走日结在 0 点附近）。
 * 一条全表 UPDATE 放在营业时段跑，会在 InnoDB 里锁住一堆行，高峰期卡顿的账算不清。
 *
 * <p><b>为什么查询时还要补一刀</b>：这个任务一天只跑一次，而券是精确到秒过期的。
 * 顾客完全可能在「刚过期、还没被扫到」的窗口里下单。
 * 所以 {@code CouponService#listMine} / {@code calcBest} 都会先对<b>当前用户</b>
 * 做一次小范围补扫（{@code expireOverdueOfUser}），核销语句本身也带
 * {@code expire_time > NOW()} 条件。三道防线，缺一道都会在边界上出事。
 *
 * <p><b>不抛异常给调度器</b>：单次失败（数据库抖动、锁等待超时）不该让整个任务停摆。
 * 这里 catch 住并记日志，下一轮 24 小时后自然重试；未标成功的券由查询时的补扫兜住。
 */
@Component
public class CouponExpireScheduler {

    private static final Logger log = LoggerFactory.getLogger(CouponExpireScheduler.class);

    private final CouponMapper couponMapper;

    public CouponExpireScheduler(CouponMapper couponMapper) {
        this.couponMapper = couponMapper;
    }

    /**
     * 每天 03:00 扫一次。
     *
     * <p>cron 写 {@code 0 0 3 * * ?} —— Spring 的 6 位格式（秒 分 时 日 月 周），
     * 最后一位 {@code ?} 表示「不指定星期」，和日期字段互斥。写成 {@code *} 在部分
     * Quartz 实现里会报错，Spring 的 CronExpression 虽然容忍，但照惯例写 {@code ?} 更安全。
     */
    @Scheduled(cron = "0 0 3 * * ?")
    public void expireOverdueCoupons() {
        try {
            int affected = couponMapper.expireOverdue();
            if (affected == 0) {
                log.info("券过期扫描完成，没有需要标记的券");
            } else {
                log.info("券过期扫描完成，标记过期 {} 张", affected);
            }
        } catch (Exception e) {
            log.error("券过期扫描失败，不影响已过期券的核销拦截（核销语句自带 expire_time 判断）", e);
        }
    }
}
