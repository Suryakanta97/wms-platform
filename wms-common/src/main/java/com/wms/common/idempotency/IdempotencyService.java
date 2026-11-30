package com.wms.common.idempotency;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

@Service
@RequiredArgsConstructor
public class IdempotencyService {

    private static final Duration DEFAULT_TTL = Duration.ofHours(24);
    private final StringRedisTemplate redisTemplate;

    public boolean tryAcquireEvent(String tenantId, String eventId) {
        String key = String.format("tenant:%s:processed:%s", tenantId, eventId);
        Boolean acquired = redisTemplate.opsForValue().setIfAbsent(key, "1", DEFAULT_TTL);
        return Boolean.TRUE.equals(acquired);
    }

    public boolean acquireLock(String tenantId, String resourceKey, Duration ttl) {
        String key = String.format("tenant:%s:lock:%s", tenantId, resourceKey);
        Boolean locked = redisTemplate.opsForValue().setIfAbsent(key, "LOCKED", ttl);
        return Boolean.TRUE.equals(locked);
    }

    public void releaseLock(String tenantId, String resourceKey) {
        String key = String.format("tenant:%s:lock:%s", tenantId, resourceKey);
        redisTemplate.delete(key);
    }
}
