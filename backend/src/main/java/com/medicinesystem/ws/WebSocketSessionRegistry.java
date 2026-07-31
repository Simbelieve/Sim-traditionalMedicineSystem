package com.medicinesystem.ws;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketSession;

import java.util.concurrent.ConcurrentHashMap;

@Component
public class WebSocketSessionRegistry {

    private static final Logger log = LoggerFactory.getLogger(WebSocketSessionRegistry.class);
    private final ConcurrentHashMap<String, WebSocketSession> localSessions = new ConcurrentHashMap<>();

    public void register(String sessionId, WebSocketSession session) {
        localSessions.put(sessionId, session);
    }

    public void unregister(String sessionId) {
        localSessions.remove(sessionId);
    }

    public WebSocketSession getLocalSession(String sessionId) {
        return localSessions.get(sessionId);
    }

    /**
     * TODO [多实例改造]: 当部署多个后端实例时, localSessions 仅持有本节点的 WebSocket 连接。
     * 要实现跨节点推送, 可以使用 Redis Pub/Sub:
     *
     * 1. 注入 StringRedisTemplate (已在 handler 中注入)
     * 2. handleTextMessage 处理完 TURN 后, 将结果 JSON 发布到 Redis 频道 "ws:result:{sessionId}"
     * 3. 新建一个 RedisMessageListener, 订阅 "ws:result:*"
     * 4. 在 onMessage 中提取 sessionId, 从 localSessions.get(sessionId) 获取 WebSocketSession 并推送
     * 5. 前端无需任何改动 — 后端透明地实现了跨节点路由
     *
     * 伪代码:
     * <pre>{@code
     * // 发送方 (RagWebSocketHandler):
     * redis.convertAndSend("ws:result:" + sessionId, jsonResult);
     *
     * // 接收方 (RedisMessageSubscriber):
     * @Component
     * public class RedisMessageSubscriber implements MessageListener {
     *     @Override
     *     public void onMessage(Message message, byte[] pattern) {
     *         String channel = new String(message.getChannel());
     *         String sessionId = channel.replace("ws:result:", "");
     *         WebSocketSession session = registry.getLocalSession(sessionId);
     *         if (session != null && session.isOpen()) {
     *             session.sendMessage(new TextMessage(message.getBody()));
     *         }
     *     }
     * }
     *
     * // Redis 配置 (RedisConfig):
     * @Bean
     * MessageListenerAdapter listenerAdapter(RedisMessageSubscriber subscriber) {
     *     return new MessageListenerAdapter(subscriber);
     * }
     * @Bean
     * RedisMessageListenerContainer container(RedisConnectionFactory factory, MessageListenerAdapter adapter) {
     *     var c = new RedisMessageListenerContainer();
     *     c.setConnectionFactory(factory);
     *     c.addMessageListener(adapter, new PatternTopic("ws:result:*"));
     *     return c;
     * }
     * }</pre>
     */
}
