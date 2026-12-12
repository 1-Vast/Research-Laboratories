package com.labflow.research.interfaces.websocket;

import com.labflow.shared.security.SecurityConfig;
import com.labflow.shared.security.SecurityProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
public class BookingSocketConfig implements WebSocketConfigurer {
    private final BookingSocket socket;
    private final SecurityProperties security;

    public BookingSocketConfig(BookingSocket socket, SecurityProperties security) {
        this.socket = socket;
        this.security = security;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(socket, SecurityConfig.BOOKING_EVENTS)
                .setAllowedOrigins(security.allowedOrigins().toArray(String[]::new));
    }
}
