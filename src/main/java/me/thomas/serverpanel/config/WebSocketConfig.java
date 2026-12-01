package me.thomas.serverpanel.config;

import me.thomas.serverpanel.process.ConsoleHandshakeInterceptor;
import me.thomas.serverpanel.process.ConsoleWebSocketHandler;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

    private final ConsoleWebSocketHandler handler;
    private final ConsoleHandshakeInterceptor interceptor;

    public WebSocketConfig(ConsoleWebSocketHandler handler, ConsoleHandshakeInterceptor interceptor) {
        this.handler = handler;
        this.interceptor = interceptor;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        // No cross-origin allowance: the console is same-origin only, which also keeps the
        // cookie-authenticated handshake out of reach of other sites.
        registry.addHandler(handler, "/ws/console").addInterceptors(interceptor);
    }
}
