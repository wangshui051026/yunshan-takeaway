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
 */
@Service
public class ShopConfigService {

    private static final Logger log = LoggerFactory.getLogger(ShopConfigService.class);
    private static final String CACHE_PREFIX = "yunshan:config:";
    private static final Duration TTL = Duration.ofMinutes(10);

    private final ShopConfigMapper shopConfigMapper;
    private final StringRedisTemplate redisTemplate;

    public ShopConfigService(ShopConfigMapper shopConfigMapper, StringRedisTemplate redisTemplate) {
        this.shopConfigMapper = shopConfigMapper;
        this.redisTemplate = redisTemplate;
    }

    public String get(String key) {
        String cacheKey = CACHE_PREFIX + key;
        try {
            String cached = redisTemplate.opsForValue().get(cacheKey);
            if (cached != null) {
                return cached;
            }
        } catch (Exception e) {
            log.debug("读缓存失败，降级直读 DB: key={} cause={}", key, e.getMessage());
        }

        ShopConfig config = shopConfigMapper.selectOne(
                new LambdaQueryWrapper<ShopConfig>().eq(ShopConfig::getConfigKey, key));
        if (config == null) {
            return null;
        }

        try {
            redisTemplate.opsForValue().set(cacheKey, config.getConfigValue(), TTL);
        } catch (Exception e) {
            log.debug("写缓存失败，忽略: key={} cause={}", key, e.getMessage());
        }
        return config.getConfigValue();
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
}
