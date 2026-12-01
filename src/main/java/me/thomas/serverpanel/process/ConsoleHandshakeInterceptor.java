package me.thomas.serverpanel.process;

import me.thomas.serverpanel.auth.AuthService;
import me.thomas.serverpanel.auth.Tokens;
import me.thomas.serverpanel.auth.User;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Map;
import java.util.Optional;

/**
 * Browsers cannot set an Authorization header on a WebSocket handshake, so the httpOnly session
 * cookie is the credential here. A handshake without a valid session is refused outright.
 */
@Component
public class ConsoleHandshakeInterceptor implements HandshakeInterceptor {

    private final AuthService authService;

    public ConsoleHandshakeInterceptor(AuthService authService) {
        this.authService = authService;
    }

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler wsHandler, Map<String, Object> attributes) {
        String token = token(request);
        Optional<User> user = authService.resolve(token);
        if (user.isEmpty()) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }
        String rawId = UriComponentsBuilder.fromUri(request.getURI()).build()
                .getQueryParams().getFirst("serverId");
        Long serverId;
        try {
            serverId = rawId == null ? null : Long.valueOf(rawId);
        } catch (NumberFormatException exception) {
            serverId = null;
        }
        if (serverId == null || serverId <= 0) {
            response.setStatusCode(HttpStatus.BAD_REQUEST);
            return false;
        }
        attributes.put(ConsoleWebSocketHandler.SERVER_ID, serverId);
        attributes.put(ConsoleWebSocketHandler.USER, user.get());
        return true;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler wsHandler, Exception exception) {
        // Nothing to clean up.
    }

    private String token(ServerHttpRequest request) {
        if (request instanceof ServletServerHttpRequest servletRequest) {
            return Tokens.from(servletRequest.getServletRequest());
        }
        String header = request.getHeaders().getFirst("Authorization");
        if (header != null && header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return header.substring(7).trim();
        }
        return null;
    }
}
