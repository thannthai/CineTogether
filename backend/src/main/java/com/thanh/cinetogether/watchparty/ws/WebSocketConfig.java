package com.thanh.cinetogether.watchparty.ws;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/**
 * The room WebSocket endpoint, {@code /ws/rooms/{roomId}}. Only the origins of the frontend are accepted (the same list as the CORS of the
 * API, {@code app.cors.allowed-origins}); a page of any other site cannot open it. The handshake itself needs no token (a browser cannot
 * send one with it), so security lets it through and the first message, AUTH, does the checking.
 */
@Configuration(proxyBeanMethods = false)
@EnableWebSocket
@EnableScheduling
@EnableConfigurationProperties(WebSocketProperties.class)
class WebSocketConfig implements WebSocketConfigurer {

    private final RoomSocketHandler handler;
    private final String[] allowedOrigins;

    WebSocketConfig(RoomSocketHandler handler, @Value("${app.cors.allowed-origins}") List<String> allowedOrigins) {
        this.handler = handler;
        this.allowedOrigins = allowedOrigins.toArray(String[]::new);
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(handler, "/ws/rooms/*").setAllowedOrigins(allowedOrigins);
    }

}
