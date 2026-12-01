package me.thomas.serverpanel.process;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import me.thomas.serverpanel.auth.User;
import me.thomas.serverpanel.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.util.Map;

@Component
public class ConsoleWebSocketHandler extends TextWebSocketHandler {

    public static final String SERVER_ID = "serverId";
    public static final String USER = "user";

    private static final Logger LOG = LoggerFactory.getLogger(ConsoleWebSocketHandler.class);

    private final ConsoleHub hub;
    private final ProcessManager processManager;
    private final ObjectMapper objectMapper;

    public ConsoleWebSocketHandler(ConsoleHub hub, ProcessManager processManager, ObjectMapper objectMapper) {
        this.hub = hub;
        this.processManager = processManager;
        this.objectMapper = objectMapper;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws IOException {
        Long serverId = serverId(session);
        if (serverId == null) {
            session.close(CloseStatus.POLICY_VIOLATION);
            return;
        }
        hub.subscribe(serverId, session);
        hub.sendTo(session, "history", Map.of("lines", processManager.history(serverId, 300)));
        hub.sendStatusTo(session, processManager.info(serverId));
        LOG.debug("console_subscribed serverId={} session={}", serverId, session.getId());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws IOException {
        Long serverId = serverId(session);
        if (serverId == null) {
            return;
        }
        JsonNode payload;
        try {
            payload = objectMapper.readTree(message.getPayload());
        } catch (IOException exception) {
            hub.sendTo(session, "notice", Map.of("message", "Malformed console message"));
            return;
        }
        if (!"command".equals(payload.path("type").asText())) {
            return;
        }
        User user = (User) session.getAttributes().get(USER);
        if (user == null || !user.role().canOperate()) {
            hub.sendTo(session, "notice", Map.of("message", "Your role cannot send commands"));
            return;
        }
        try {
            processManager.sendCommand(serverId, payload.path("command").asText(""));
        } catch (ApiException exception) {
            hub.sendTo(session, "notice", Map.of("message", exception.getMessage()));
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Long serverId = serverId(session);
        if (serverId != null) {
            hub.unsubscribe(serverId, session);
        }
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        Long serverId = serverId(session);
        if (serverId != null) {
            hub.unsubscribe(serverId, session);
        }
        LOG.debug("console_transport_error session={} reason={}", session.getId(), exception.getMessage());
    }

    private Long serverId(WebSocketSession session) {
        Object value = session.getAttributes().get(SERVER_ID);
        return value instanceof Long id ? id : null;
    }
}
