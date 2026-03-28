package com.sky.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import java.time.Duration;
import java.util.Set;

@Component
public class CacheConsistencyService {

    @Autowired
    private RedisTemplate<String, Object> redisTemplate;

    private ThreadPoolTaskScheduler scheduler;

    @PostConstruct
    public void init() {
        scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(2);
        scheduler.setThreadNamePrefix("cache-delay-delete-");
        scheduler.initialize();
    }

    public void doubleDelete(String key) {
        redisTemplate.delete(key);
        scheduler.schedule(() -> redisTemplate.delete(key),
                java.util.Date.from(java.time.Instant.now().plus(Duration.ofMillis(500))));
    }

    public void doubleDeleteByPattern(String pattern) {
        Set<String> keys = redisTemplate.keys(pattern);
        if (keys != null && !keys.isEmpty()) {
            redisTemplate.delete(keys);
            scheduler.schedule(() -> {
                Set<String> delayedKeys = redisTemplate.keys(pattern);
                if (delayedKeys != null && !delayedKeys.isEmpty()) {
                    redisTemplate.delete(delayedKeys);
                }
            }, java.util.Date.from(java.time.Instant.now().plus(Duration.ofMillis(500))));
        }
    }
}
