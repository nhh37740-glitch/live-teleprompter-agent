package com.teleprompter.pipeline;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.teleprompter.sellingpoint.EmbeddingCache;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

@Component
public class RedisEmbeddingCache implements EmbeddingCache {

    private static final Logger log = LoggerFactory.getLogger(RedisEmbeddingCache.class);
    private static final Duration EMBEDDING_TTL = Duration.ofHours(24);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public RedisEmbeddingCache(StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        this.redisTemplate =
                Objects.requireNonNull(redisTemplate, "redisTemplate must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    @Override
    public Optional<double[]> get(String cacheKey) {
        if (cacheKey == null || cacheKey.isBlank()) {
            return Optional.empty();
        }
        try {
            String raw = redisTemplate.opsForValue().get(RedisKeys.embedding(cacheKey));
            if (raw == null || raw.isBlank()) {
                return Optional.empty();
            }
            double[] vector = objectMapper.readValue(raw, double[].class);
            if (vector == null || vector.length == 0) {
                return Optional.empty();
            }
            return Optional.of(vector);
        } catch (Exception ex) {
            log.warn("Failed to read embedding vector from Redis: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public void put(String cacheKey, double[] vector) {
        if (cacheKey == null || cacheKey.isBlank() || vector == null || vector.length == 0) {
            return;
        }
        try {
            String json = objectMapper.writeValueAsString(vector);
            redisTemplate.opsForValue().set(RedisKeys.embedding(cacheKey), json, EMBEDDING_TTL);
        } catch (Exception ex) {
            log.warn("Failed to cache embedding vector in Redis: {}", ex.getMessage());
        }
    }
}
