package com.medicinesystem.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.medicinesystem.ai.rag.RagChatService;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.util.ArrayList;
import java.util.List;

@Component
public class RagWebSocketHandler extends TextWebSocketHandler {

    private final RagChatService ragChatService;
    private final ObjectMapper objectMapper;
    private final WebSocketSessionRegistry sessionRegistry;

    public RagWebSocketHandler(RagChatService ragChatService, ObjectMapper objectMapper,
                               WebSocketSessionRegistry sessionRegistry) {
        this.ragChatService = ragChatService;
        this.objectMapper = objectMapper;
        this.sessionRegistry = sessionRegistry;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        // 以 session.getId() 注册，前端可通过 URL 参数或首条消息携带 sessionId
        String sessionId = session.getId();
        sessionRegistry.register(sessionId, session);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        sessionRegistry.unregister(session.getId());

        // TODO [多实例]: 当使用 Redis Pub/Sub 跨节点推送时，
        // 需要在 Redis 中清除 session 映射，避免向已关闭连接发消息。
        // 例如: redis.delete("ws:route:" + session.getId());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        JsonNode root = objectMapper.readTree(message.getPayload());
        String type = root.path("type").asText("TURN");

        if ("RESET".equalsIgnoreCase(type)) {
            session.sendMessage(new TextMessage(objectMapper.createObjectNode().put("ok", true).toString()));
            return;
        }

        String userId = root.path("userId").asText("anonymous");
        String sessionId = root.path("sessionId").asText("");

        // 如果前端传了 sessionId，用前端的；否则用 WebSocket 原生 id
        String effectiveSessionId = (sessionId != null && !sessionId.isBlank()) ? sessionId : session.getId();
        sessionRegistry.register(effectiveSessionId, session);

        List<String> symptoms = new ArrayList<>();
        if (root.has("symptoms") && root.get("symptoms").isArray()) {
            for (JsonNode n : root.get("symptoms")) {
                symptoms.add(n.asText());
            }
        }

        String userText = root.path("userText").asText("");

        var progressCallback = (java.util.function.Consumer<String>) json -> {
            try {
                if (session.isOpen()) {
                    ObjectNode msg = objectMapper.createObjectNode();
                    msg.put("type", "PROGRESS");
                    msg.put("data", json);
                    session.sendMessage(new TextMessage(objectMapper.writeValueAsString(msg)));
                }
            } catch (Exception ignored) {
            }
        };

        try {
            RagChatService.RagTurnResult res = ragChatService.turn(effectiveSessionId, userId, symptoms, userText, progressCallback);
            ObjectNode out = objectMapper.createObjectNode();
            out.put("sessionId", res.sessionId());
            out.put("nextQuestion", res.nextQuestion());
            out.put("type", "RESULT");
            out.set("syndromeHeatmap", objectMapper.valueToTree(res.syndromeHeatmap()));
            out.set("prescriptions", objectMapper.valueToTree(res.prescriptions()));
            out.set("removedHallucinations", objectMapper.valueToTree(res.removedHallucinations()));
            out.set("debug", res.debug());

            // TODO [多实例]: 替换为 Redis Pub/Sub 发布, 而非直接发送
            // redis.convertAndSend("ws:result:" + effectiveSessionId, objectMapper.writeValueAsString(out));
            session.sendMessage(new TextMessage(objectMapper.writeValueAsString(out)));
        } catch (Exception e) {
            ObjectNode err = objectMapper.createObjectNode();
            err.put("type", "ERROR");
            err.put("error", e.getMessage());
            session.sendMessage(new TextMessage(objectMapper.writeValueAsString(err)));
        }
    }
}
