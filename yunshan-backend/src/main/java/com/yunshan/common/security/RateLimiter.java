package com.yunshan.common.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 轻量限流：单机内存滑动窗口。
 *
 * <p>用途：挡住验证码轰炸与登录撞库。单机足够（本项目单实例部署），
 * 换多实例时替换为 Redis 实现即可，调用方不用改。
 */
@Component
public class RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);
    private static final int MAX_KEYS = 10_000;

    private final Map<String, Deque<Long>> hits = new ConcurrentHashMap<>();

    /**
     * @param key      限流维度，如 "sms:13800138000"
     * @param limit    窗口内允许次数
     * @param windowMs 窗口长度（毫秒）
     * @return true 表示放行，false 表示超出限制
     */
    public boolean allow(String key, int limit, long windowMs) {
        long now = System.currentTimeMillis();
        long floor = now - windowMs;

        // 防止恶意 key 撑爆内存
        if (hits.size() > MAX_KEYS) {
            hits.clear();
            log.warn("限流器 key 数量超限，已清空重建");
        }

        Deque<Long> queue = hits.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (queue) {
            while (!queue.isEmpty() && queue.peekFirst() < floor) {
                queue.pollFirst();
            }
            if (queue.size() >= limit) {
                return false;
            }
            queue.addLast(now);
            return true;
        }
    }

    /** 还剩多少毫秒可以再试（用于给前端提示，非精确）。 */
    public long remainingMs(String key, long windowMs) {
        Deque<Long> queue = hits.get(key);
        if (queue == null || queue.isEmpty()) {
            return 0;
        }
        synchronized (queue) {
            Long first = queue.peekFirst();
            if (first == null) {
                return 0;
            }
            return Math.max(0, first + windowMs - System.currentTimeMillis());
        }
    }
}
