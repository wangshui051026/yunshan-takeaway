package com.yunshan.websocket;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/**
 * WebSocket 端点注册：{@code /ws/shop} 供商家端接来单提醒。
 *
 * <p>注意与 {@code AuthInterceptor} 的分工：拦截器只覆盖 {@code /api/**}，
 * WebSocket 的令牌校验在 {@link ShopNotifyHandler#afterConnectionEstablished} 里自己做。
 */
@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

    private final ShopNotifyHandler shopNotifyHandler;

    public WebSocketConfig(ShopNotifyHandler shopNotifyHandler) {
        this.shopNotifyHandler = shopNotifyHandler;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        // 本地开发：商家端 dev server（8081）与 nginx（80）都要能连
        registry.addHandler(shopNotifyHandler, "/ws/shop")
                .setAllowedOriginPatterns("*");
    }
}
