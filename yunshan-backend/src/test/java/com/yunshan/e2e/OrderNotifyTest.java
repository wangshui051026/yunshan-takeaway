package com.yunshan.e2e;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 来单推送（W2-④）：真起一个端口连 WebSocket，下单支付后商家端必须收到 new-order。
 *
 * <p>不是 mock：这里用的是真实 HTTP + 真实 WS 握手，能验到令牌校验、事务提交后推送两件事。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@com.yunshan.testsupport.CleanExtensionTables
class OrderNotifyTest {

    @LocalServerPort
    private int port;

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("支付成功 → 商家端收到 new-order 推送")
    void paidOrderShouldPushToShop() throws Exception {
        String shopToken = loginShop();
        BlockingQueue<String> inbox = new LinkedBlockingQueue<>();

        WebSocketSession session = connect(shopToken, inbox);
        String hello = inbox.poll(5, TimeUnit.SECONDS);
        assertNotNull(hello, "连上后应立刻收到 connected 首帧");
        assertEquals("connected", objectMapper.readTree(hello).get("type").asText());

        String userToken = loginUser();
        long orderId = submitOrder(userToken);
        payOrder(userToken, orderId);

        String pushed = awaitType(inbox, "new-order", 8000);
        JsonNode payload = objectMapper.readTree(pushed);
        assertEquals(orderId, payload.get("orderId").asLong());
        assertEquals(2, payload.get("status").asInt(), "推的是待接单状态");
        assertTrue(payload.get("amount").asDouble() > 0, "推送里要带金额");
        assertNotNull(payload.get("number").asText());

        session.close();
    }

    @Test
    @DisplayName("令牌不对：握手被拒，收不到 connected")
    void invalidTokenShouldBeRejected() throws Exception {
        BlockingQueue<String> inbox = new LinkedBlockingQueue<>();
        CountDownLatch closed = new CountDownLatch(1);

        StandardWebSocketClient client = new StandardWebSocketClient();
        client.doHandshake(new TextWebSocketHandler() {
            @Override
            protected void handleTextMessage(WebSocketSession session, TextMessage message) {
                inbox.offer(message.getPayload());
            }

            @Override
            public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
                closed.countDown();
            }
        }, "ws://127.0.0.1:" + port + "/ws/shop?token=not-a-jwt").get(5, TimeUnit.SECONDS);

        assertTrue(closed.await(5, TimeUnit.SECONDS), "无效令牌应被服务端关闭");
        String message = inbox.poll(500, TimeUnit.MILLISECONDS);
        assertTrue(message == null, "不应收到 connected 首帧，实际收到：" + message);
    }

    private WebSocketSession connect(String token, BlockingQueue<String> inbox) throws Exception {
        StandardWebSocketClient client = new StandardWebSocketClient();
        WebSocketSession session = client.doHandshake(new TextWebSocketHandler() {
            @Override
            protected void handleTextMessage(WebSocketSession session, TextMessage message) {
                inbox.offer(message.getPayload());
            }
        }, "ws://127.0.0.1:" + port + "/ws/shop?token=" + token).get(5, TimeUnit.SECONDS);
        assertTrue(session.isOpen(), "握手应成功");
        return session;
    }

    private String awaitType(BlockingQueue<String> inbox, String type, long timeoutMs) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            String raw = inbox.poll(300, TimeUnit.MILLISECONDS);
            if (raw == null) {
                continue;
            }
            JsonNode node = objectMapper.readTree(raw);
            if (type.equals(node.path("type").asText())) {
                return raw;
            }
        }
        throw new AssertionError("超时未收到 type=" + type + " 的推送");
    }

    private String loginShop() throws Exception {
        String body = "{\"username\":\"shop01\",\"password\":\"123456\"}";
        JsonNode data = post("/api/shop/auth/login", body, null);
        return data.get("token").asText();
    }

    private String loginUser() throws Exception {
        JsonNode data = post("/api/user/auth/login",
                "{\"phone\":\"13800138000\",\"code\":\"1234\"}", null);
        return data.get("token").asText();
    }

    private long submitOrder(String token) throws Exception {
        String body = "{\"items\":[{\"dishId\":17,\"number\":1}],"
                + "\"idempotencyKey\":\"ws-test-" + UUID.randomUUID() + "\"}";
        JsonNode data = post("/api/user/order/submit", body, token);
        return data.get("orderId").asLong();
    }

    private void payOrder(String token, long orderId) throws Exception {
        post("/api/user/order/" + orderId + "/pay", "{\"payMethod\":1}", token);
    }

    private JsonNode post(String path, String body, String token) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            headers.setBearerAuth(token);
        }
        String raw = rest.postForObject("http://127.0.0.1:" + port + path,
                new HttpEntity<>(body, headers), String.class);
        JsonNode root = objectMapper.readTree(raw);
        assertEquals(200, root.path("code").asInt(), "接口失败：" + raw);
        return root.get("data");
    }
}
