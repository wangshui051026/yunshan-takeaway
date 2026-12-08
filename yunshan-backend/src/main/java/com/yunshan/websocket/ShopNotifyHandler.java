package com.yunshan.websocket;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.security.Audience;
import com.yunshan.security.JwtTokenProvider;
import io.jsonwebtoken.Claims;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 商家端来单推送。
 *
 * <p>握手时校验 {@code shop} 受众令牌：浏览器无法在 WebSocket 上自定义 header，
 * 因此令牌走 query（{@code /ws/shop?token=xxx}）。代价是令牌可能出现在访问日志里，
 * 本地演示可接受；上线应换成"连上后第一帧发令牌"或短期一次性 ticket。
 *
 * <p>心跳走文本 {@code ping/pong}：nginx 默认 60s 空闲断连，客户端 25s 发一次即可续命。
 */
@Component
public class ShopNotifyHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(ShopNotifyHandler.class);

    /** 自定义关闭码：令牌无效 */
    private static final CloseStatus UNAUTHORIZED =
            new CloseStatus(4001, "invalid or missing token");

    private final JwtTokenProvider jwtTokenProvider;
    private final ObjectMapper objectMapper;

    private final Map<String, WebSocketSession> sessions = new ConcurrentHashMap<>();
    private final Map<String, Long> shopIdOfSession = new ConcurrentHashMap<>();

    public ShopNotifyHandler(JwtTokenProvider jwtTokenProvider, ObjectMapper objectMapper) {
        this.jwtTokenProvider = jwtTokenProvider;
        this.objectMapper = objectMapper;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        String token = tokenOf(session);
        if (token == null) {
            session.close(UNAUTHORIZED);
            return;
        }
        Long shopId;
        try {
            // 必须按 SHOP 受众校验：用户令牌 / 后台令牌都进不来
            Claims claims = jwtTokenProvider.parse(token, Audience.SHOP);
            shopId = jwtTokenProvider.subjectIdOf(claims);
        } catch (BusinessException e) {
            log.warn("WS 握手令牌无效：{}", e.getMessage());
            session.close(UNAUTHORIZED);
            return;
        }

        sessions.put(session.getId(), session);
        shopIdOfSession.put(session.getId(), shopId);

        Map<String, Object> hello = new LinkedHashMap<>();
        hello.put("type", "connected");
        hello.put("shopId", shopId);
        hello.put("online", sessions.size());
        send(session, hello);
        log.info("WS 已连接 shopId={} 在线={}", shopId, sessions.size());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        String payload = message.getPayload();
        if (payload == null) {
            return;
        }
        if ("ping".equals(payload.trim())) {
            session.sendMessage(new TextMessage("pong"));
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        sessions.remove(session.getId());
        shopIdOfSession.remove(session.getId());
        log.info("WS 断开 sessionId={} status={} 在线={}", session.getId(), status.getCode(), sessions.size());
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        log.warn("WS 传输异常 sessionId={} err={}", session.getId(), exception.getMessage());
        sessions.remove(session.getId());
        shopIdOfSession.remove(session.getId());
    }

    /** 给所有在线商家端广播一条消息；失败只记日志，绝不影响主流程。 */
    public void broadcast(Object payload) {
        if (sessions.isEmpty()) {
            return;
        }
        String json;
        try {
            json = objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            log.warn("WS 消息序列化失败：{}", e.getMessage());
            return;
        }
        sessions.forEach((id, session) -> {
            if (!session.isOpen()) {
                sessions.remove(id);
                shopIdOfSession.remove(id);
                return;
            }
            try {
                // 同一 session 并发写会抛 IllegalStateException，必须串行
                synchronized (session) {
                    session.sendMessage(new TextMessage(json));
                }
            } catch (Exception e) {
                log.warn("WS 推送失败 sessionId={} err={}", id, e.getMessage());
                sessions.remove(id);
            }
        });
    }

    public int onlineCount() {
        return sessions.size();
    }

    private void send(WebSocketSession session, Object payload) {
        try {
            synchronized (session) {
                session.sendMessage(new TextMessage(objectMapper.writeValueAsString(payload)));
            }
        } catch (Exception e) {
            log.warn("WS 首帧发送失败：{}", e.getMessage());
        }
    }

    private String tokenOf(WebSocketSession session) {
        if (session.getUri() == null) {
            return null;
        }
        String token = UriComponentsBuilder.fromUri(session.getUri())
                .build().getQueryParams().getFirst("token");
        return token == null || token.trim().isEmpty() ? null : token.trim();
    }
}
