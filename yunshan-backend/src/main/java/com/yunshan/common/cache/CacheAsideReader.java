package com.yunshan.common.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.function.Supplier;

/**
 * 通用「Redis 缓存 + 熔断降级」读取器。
 *
 * <p>这套模式原本写在 {@code ShopConfigService} 里，菜单缓存也要用同一套语义，
 * 所以抽出来 —— 抄一遍会让熔断窗口变成两个独立的计时器，Redis 抖动时一个降级、
 * 一个还在等超时，故障表现就变得不可预测了。
 *
 * <p>三条不可妥协：
 * <ol>
 *   <li><b>缓存是加速项不是依赖项</b>：读缓存失败立刻回落源函数，绝不让 Redis 挂掉拖垮接口；</li>
 *   <li><b>失败后熔断 30 秒</b>：否则每个请求都要等一次连接超时（实测 2 秒级），
 *       单次抖动会被放大成持续卡顿；</li>
 *   <li><b>写缓存失败只记日志</b>：业务结果已经拿到了，没必要因为存不进缓存而报错。</li>
 * </ol>
 */
@Component
public class CacheAsideReader {

    private static final Logger log = LoggerFactory.getLogger(CacheAsideReader.class);

    /** 熔断窗口：Redis 故障后这段时间内跳过缓存，避免每个请求都等超时。 */
    private static final long REDIS_COOLDOWN_MS = 30_000L;

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    /** 熔断到期时间戳（0 表示不熔断）。 */
    private volatile long redisDownUntil = 0L;

    public CacheAsideReader(StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    /**
     * 读缓存；没有就调 {@code loader} 回源并写回缓存。
     *
     * @param key    缓存键（调用方负责加命名空间前缀，避免不同业务的键撞车）
     * @param ttl    过期时间。菜单这种「改完要立刻看到」的场景用短 TTL（60 秒）
     * @param type   反序列化目标类型
     * @param loader 回源函数
     */
    public <T> T get(String key, Duration ttl, Class<T> type, Supplier<T> loader) {
        if (redisAvailable()) {
            try {
                String cached = redisTemplate.opsForValue().get(key);
                if (cached != null) {
                    return objectMapper.readValue(cached, type);
                }
            } catch (Exception e) {
                // 反序列化失败也算缓存不可用：可能是旧结构残留，删掉重来
                markRedisDown(e);
                evictQuietly(key);
            }
        }

        T fresh = loader.get();
        if (fresh != null && redisAvailable()) {
            try {
                redisTemplate.opsForValue().set(key, objectMapper.writeValueAsString(fresh), ttl);
            } catch (Exception e) {
                markRedisDown(e);
            }
        }
        return fresh;
    }

    /** 主动失效：商家改完菜品/套餐后调用，让顾客立刻看到新菜单。 */
    public void evict(String key) {
        evictQuietly(key);
    }

    private void evictQuietly(String key) {
        if (!redisAvailable()) {
            return;
        }
        try {
            redisTemplate.delete(key);
        } catch (Exception e) {
            markRedisDown(e);
        }
    }

    private boolean redisAvailable() {
        return System.currentTimeMillis() >= redisDownUntil;
    }

    private void markRedisDown(Exception e) {
        redisDownUntil = System.currentTimeMillis() + REDIS_COOLDOWN_MS;
        log.warn("Redis 不可用，{} 秒内降级直读源数据：{}", REDIS_COOLDOWN_MS / 1000, e.getMessage());
    }
}
