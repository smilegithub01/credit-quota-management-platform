package com.bank.creditquota.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDate;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 按用户维度的每日 LLM 调用限流器。
 * 优先使用现有 Redis；Redis 不可用或异常时优雅降级为进程内计数。
 */
@Component
public class AiDailyQuotaLimiter {

    private static final Logger log = LoggerFactory.getLogger(AiDailyQuotaLimiter.class);
    private static final Duration KEY_TTL = Duration.ofHours(25);

    private final StringRedisTemplate redisTemplate;
    private final ConcurrentHashMap<String, AtomicInteger> localCounters = new ConcurrentHashMap<>();

    public AiDailyQuotaLimiter(@Autowired(required = false) StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    /**
     * 尝试消耗 1 次当日配额。
     *
     * @return true 表示允许调用 LLM；false 表示已超限
     */
    public boolean tryConsume(String userId, int dailyLimit) {
        if (dailyLimit <= 0) {
            return false;
        }
        String dayKey = buildKey(userId);
        if (redisTemplate != null) {
            try {
                Long count = redisTemplate.opsForValue().increment(dayKey);
                if (count != null && count == 1L) {
                    redisTemplate.expire(dayKey, KEY_TTL);
                }
                return count != null && count <= dailyLimit;
            } catch (Exception e) {
                log.warn("ai_quota_redis_degraded reason={}", e.getClass().getSimpleName());
            }
        }
        AtomicInteger counter = localCounters.computeIfAbsent(dayKey, k -> new AtomicInteger(0));
        return counter.incrementAndGet() <= dailyLimit;
    }

    /**
     * 查询当前用户当日剩余配额。
     */
    public int getRemaining(String userId, int dailyLimit) {
        if (dailyLimit <= 0) {
            return 0;
        }
        String dayKey = buildKey(userId);
        int used = 0;
        if (redisTemplate != null) {
            try {
                String val = redisTemplate.opsForValue().get(dayKey);
                if (val != null) {
                    used = Integer.parseInt(val);
                }
                return Math.max(0, dailyLimit - used);
            } catch (Exception e) {
                log.warn("ai_quota_redis_read_degraded reason={}", e.getClass().getSimpleName());
            }
        }
        AtomicInteger counter = localCounters.get(dayKey);
        if (counter != null) {
            used = counter.get();
        }
        return Math.max(0, dailyLimit - used);
    }

    private String buildKey(String userId) {
        String safeUser = (userId == null || userId.isBlank()) ? "anonymous" : userId.trim();
        return "uqms:llm:daily:" + LocalDate.now() + ":" + safeUser;
    }
}
