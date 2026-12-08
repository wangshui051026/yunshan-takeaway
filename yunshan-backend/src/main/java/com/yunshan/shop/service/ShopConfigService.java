package com.yunshan.shop.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yunshan.shop.entity.ShopConfig;
import com.yunshan.shop.mapper.ShopConfigMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

/**
 * 店铺参数读取：先读 Redis，读失败降级直读 DB；写缓存失败只记日志（C5）。
 *
 * <p>降级必须是"快降级"：Redis 挂掉时若每次都等连接超时，会把支付这种主链路拖到几秒。
 * 这里加 30 秒熔断窗口——一旦失败，接下来 30 秒直接读 DB，不再试 Redis。
 */
@Service
public class ShopConfigService {

    private static final Logger log = LoggerFactory.getLogger(ShopConfigService.class);
    private static final String CACHE_PREFIX = "yunshan:config:";
    private static final Duration TTL = Duration.ofMinutes(10);
    /** 熔断窗口：Redis 故障后这段时间内跳过缓存，避免每个请求都等超时。 */
    private static final long REDIS_COOLDOWN_MS = 30_000L;

    private final ShopConfigMapper shopConfigMapper;
    private final StringRedisTemplate redisTemplate;

    /** 熔断到期时间戳（0 表示不熔断）。 */
    private volatile long redisDownUntil = 0L;

    public ShopConfigService(ShopConfigMapper shopConfigMapper, StringRedisTemplate redisTemplate) {
        this.shopConfigMapper = shopConfigMapper;
        this.redisTemplate = redisTemplate;
    }

    public String get(String key) {
        if (redisAvailable()) {
            String cacheKey = CACHE_PREFIX + key;
            try {
                String cached = redisTemplate.opsForValue().get(cacheKey);
                if (cached != null) {
                    return cached;
                }
            } catch (Exception e) {
                markRedisDown(e);
            }
        }
        return getFromDb(key);
    }

    public int getInt(String key, int defaultValue) {
        String value = get(key);
        if (value == null || value.trim().isEmpty()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    private boolean redisAvailable() {
        return System.currentTimeMillis() >= redisDownUntil;
    }

    private void markRedisDown(Exception e) {
        redisDownUntil = System.currentTimeMillis() + REDIS_COOLDOWN_MS;
        log.warn("Redis 不可用，{} 秒内降级直读 DB：{}", REDIS_COOLDOWN_MS / 1000, e.getMessage());
    }

    private String getFromDb(String key) {
        ShopConfig config = shopConfigMapper.selectOne(
                new LambdaQueryWrapper<ShopConfig>().eq(ShopConfig::getConfigKey, key));
        if (config == null) {
            return null;
        }
        if (redisAvailable()) {
            try {
                redisTemplate.opsForValue().set(CACHE_PREFIX + key, config.getConfigValue(), TTL);
            } catch (Exception e) {
                markRedisDown(e);
            }
        }
        return config.getConfigValue();
    }
}
