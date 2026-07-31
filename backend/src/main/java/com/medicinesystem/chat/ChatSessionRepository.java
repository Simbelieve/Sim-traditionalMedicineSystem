package com.medicinesystem.chat;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Repository
public class ChatSessionRepository {
    private static final Duration TTL = Duration.ofHours(6);

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final Map<String, RagSessionState> memoryFallback = new ConcurrentHashMap<>();
    private volatile boolean redisAvailable = true;

    public ChatSessionRepository(StringRedisTemplate redis, ObjectMapper objectMapper) {
        this.redis = redis;
        this.objectMapper = objectMapper;
    }

    public String createSession(RagSessionState initial) throws Exception {
        String id = UUID.randomUUID().toString();
        save(id, initial);
        return id;
    }

    public Optional<RagSessionState> find(String sessionId) {
        // 尝试 Redis
        if (redisAvailable) {
            try {
                String v = redis.opsForValue().get(key(sessionId));
                if (v != null && !v.isBlank()) {
                    RagSessionState state = objectMapper.readValue(v, RagSessionState.class);
                    memoryFallback.put(sessionId, state);
                    return Optional.of(state);
                }
            } catch (Exception e) {
                redisAvailable = false;
            }
        }
        // 内存回退
        RagSessionState cached = memoryFallback.get(sessionId);
        if (cached != null) {
            return Optional.of(cached);
        }
        return Optional.empty();
    }

    public void save(String sessionId, RagSessionState state) throws Exception {
        // 始终保存到内存
        memoryFallback.put(sessionId, state);
        // 尝试 Redis
        if (redisAvailable) {
            try {
                redis.opsForValue().set(key(sessionId), objectMapper.writeValueAsString(state), TTL);
            } catch (Exception e) {
                redisAvailable = false;
            }
        }
    }

    public void touch(String sessionId) {
        memoryFallback.get(sessionId); // keep alive in memory
        if (redisAvailable) {
            try {
                redis.expire(key(sessionId), TTL);
            } catch (Exception e) {
                redisAvailable = false;
            }
        }
    }

    private static String key(String sessionId) {
        return "rag:session:" + sessionId;
    }
}
