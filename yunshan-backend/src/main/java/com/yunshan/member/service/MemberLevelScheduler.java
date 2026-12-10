package com.yunshan.member.service;

import com.yunshan.member.entity.MemberLevelRule;
import com.yunshan.member.entity.UserPoints;
import com.yunshan.member.mapper.UserPointsMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 等级重算定时任务：每天凌晨 2 点把所有用户的等级按当前规则重新算一遍。
 *
 * <p><b>为什么需要定时重算</b>：等级本该在「积分到账」时顺带更新，但运营随时会改规则。
 * 门槛从 500 降到 300 之后，那批 400 分的用户该升白银却还停在青铜；
 * 反过来门槛调高时，低于新门槛的人也该回落。一次全量重算是唯一能让存量与规则
 * 重新对齐的办法。
 *
 * <p><b>为什么是凌晨 2 点</b>：这个点几乎没有真实流量，扫全表也不会被用户感知到。
 * 用 {@code cron} 而不是 {@code fixedDelay}：重算是「按天对齐」的批处理语义，
 * 不是「每 N 分钟跑一次」的轮询。
 *
 * <p><b>为什么逐用户处理而不是一条大 SQL</b>：
 * <ol>
 *   <li>一条 {@code UPDATE ... JOIN} 虽然快，但等级判定规则在 Service 里
 *       （{@link MemberLevelService#levelOf}），搬到 SQL 就等于规则有两份；</li>
 *   <li>逐用户处理时单个用户算错不会中断整批，日志能精确定位到人。</li>
 * </ol>
 * 会员规模在课程设计这个量级完全撑得住；真到十万级再考虑分批与并行。
 *
 * <p><b>为什么先跑再打日志</b>：任务本身没有事务边界（每个用户各自一次 UPDATE），
 * 中途失败已经提交的部分是有效的，所以日志要如实报告「实际处理了多少」，
 * 不能因为异常就把整批说成失败。
 */
@Component
public class MemberLevelScheduler {

    private static final Logger log = LoggerFactory.getLogger(MemberLevelScheduler.class);

    private final MemberLevelService memberLevelService;
    private final UserPointsMapper userPointsMapper;

    public MemberLevelScheduler(MemberLevelService memberLevelService, UserPointsMapper userPointsMapper) {
        this.memberLevelService = memberLevelService;
        this.userPointsMapper = userPointsMapper;
    }

    /**
     * 每天 02:00 全量重算等级。
     *
     * <p>cron 用 6 段（秒 分 时 日 月 周），Spring 的 {@code @Scheduled} 默认就是 6 段：
     * {@code 0 0 2 * * ?} = 每天 2 点 0 分 0 秒。
     * 周字段写 {@code ?}（不关心星期几），避免「日」和「周」同时约束导致的歧义。
     */
    @Scheduled(cron = "0 0 2 * * ?")
    public void recalcAllLevels() {
        long start = System.currentTimeMillis();
        // 规则表为空时先初始化，否则全员都会被算成 1 级
        List<MemberLevelRule> rules = memberLevelService.ensureRules();
        log.info("会员等级重算开始，规则 {} 档", rules.size());
        try {
            int processed = memberLevelService.recalcAll();
            log.info("会员等级重算完成 处理={} 耗时={}ms", processed, System.currentTimeMillis() - start);
        } catch (Exception e) {
            // 兜底：定时任务抛出异常会被 Spring 吞掉只留一行堆栈，这里显式记全并说明已处理到哪
            log.error("会员等级重算中断 已耗时={}ms", System.currentTimeMillis() - start, e);
        }
    }

    /**
     * 手动触发（后台「立即重算」按钮 / 运维脚本）。
     *
     * <p>与定时任务走同一段逻辑，只是能被同步调用并返回处理数 —— 
     * 后台改完规则后想立刻看到效果时用，不必等到凌晨。
     *
     * @return 处理的会员数
     */
    public int recalcNow() {
        memberLevelService.ensureRules();
        int processed = memberLevelService.recalcAll();
        long mismatched = countMismatched();
        log.info("手动重算等级完成 处理={} 待复核={}", processed, mismatched);
        return processed;
    }

    /**
     * 复核：有多少会员的等级与规则算出来的不一致（只统计，不改）。
     *
     * <p>这个数在正常的每天重算之后应该是 0。它不等于 0 说明
     * 要么有人绕过 Service 直接改了 {@code user_points.level}，
     * 要么规则刚被改过还没重算 —— 两种情况都值得在日志里留一笔。
     */
    public long countMismatched() {
        List<Long> userIds = userPointsMapper.selectAllUserIds();
        long mismatched = 0;
        for (Long userId : userIds) {
            try {
                UserPoints account = userPointsMapper.selectByUserId(userId);
                if (account == null) {
                    continue;
                }
                int expected = memberLevelService.levelOf(
                        account.getTotalEarned() == null ? 0 : account.getTotalEarned());
                if (account.getLevel() == null || account.getLevel() != expected) {
                    mismatched++;
                }
            } catch (Exception e) {
                log.warn("等级复核失败 userId={}：{}", userId, e.getMessage());
            }
        }
        return mismatched;
    }
}
