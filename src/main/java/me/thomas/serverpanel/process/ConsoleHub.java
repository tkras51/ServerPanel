package me.thomas.serverpanel.process;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Registry of console subscribers and the only place that writes to them. Every send is
 * serialised per session because a WebSocket session is not safe for concurrent writes.
 */
@Component
public class ConsoleHub {

    private static final Logger LOG = LoggerFactory.getLogger(ConsoleHub.class);

    private final Map<Long, Set<WebSocketSession>> subscribers = new ConcurrentHashMap<>();
    private final ObjectMapper objectMapper;

    public ConsoleHub(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public void subscribe(long serverId, WebSocketSession session) {
        subscribers.computeIfAbsent(serverId, id -> ConcurrentHashMap.newKeySet()).add(session);
    }

    public void unsubscribe(long serverId, WebSocketSession session) {
        Set<WebSocketSession> sessions = subscribers.get(serverId);
        if (sessions != null) {
            sessions.remove(session);
            if (sessions.isEmpty()) {
                subscribers.remove(serverId, sessions);
            }
        }
    }

    public void sendLine(long serverId, String line) {
        send(serverId, "line", Map.of("line", line));
    }

    public void sendHistory(long serverId, Iterable<String> lines) {
        send(serverId, "history", Map.of("lines", lines));
    }

    public void sendStatus(long serverId, RuntimeInfo info) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("status", info.status().name());
        payload.put("players", info.players());
        payload.put("maxPlayers", info.maxPlayers());
        payload.put("tps", info.tps());
        payload.put("uptimeSeconds", info.uptimeSeconds());
        payload.put("cpuLoad", info.cpuLoad());
        payload.put("memoryBytes", info.memoryBytes());
        payload.put("pid", info.pid());
        send(serverId, "status", payload);
    }

    public void sendNotice(long serverId, String message) {
        send(serverId, "notice", Map.of("message", message));
    }

    public void sendStatusTo(WebSocketSession session, RuntimeInfo info) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("status", info.status().name());
        payload.put("players", info.players());
        payload.put("maxPlayers", info.maxPlayers());
        payload.put("tps", info.tps());
        payload.put("uptimeSeconds", info.uptimeSeconds());
        payload.put("cpuLoad", info.cpuLoad());
        payload.put("memoryBytes", info.memoryBytes());
        payload.put("pid", info.pid());
        sendTo(session, "status", payload);
    }

    public void sendTo(WebSocketSession session, String type, Object payload) {
        try {
            String json = objectMapper.writeValueAsString(Map.of("type", type, "data", payload));
            synchronized (session) {
                if (session.isOpen()) {
                    session.sendMessage(new TextMessage(json));
                }
            }
        } catch (IOException | IllegalStateException exception) {
            LOG.debug("console_session_send_failed session={} reason={}", session.getId(), exception.getMessage());
            closeQuietly(session);
        }
    }

    private void send(long serverId, String type, Object payload) {
        Set<WebSocketSession> sessions = subscribers.get(serverId);
        if (sessions == null || sessions.isEmpty()) {
            return;
        }
        String json;
        try {
            json = objectMapper.writeValueAsString(Map.of("type", type, "data", payload));
        } catch (IOException exception) {
            LOG.warn("console_serialisation_failed serverId={} message={}", serverId, exception.getMessage());
            return;
        }
        TextMessage message = new TextMessage(json);
        for (WebSocketSession session : sessions) {
            try {
                synchronized (session) {
                    if (session.isOpen()) {
                        session.sendMessage(message);
                    }
                }
            } catch (IOException | IllegalStateException exception) {
                LOG.debug("console_send_failed serverId={} reason={}", serverId, exception.getMessage());
                closeQuietly(session);
                unsubscribe(serverId, session);
            }
        }
    }

    private void closeQuietly(WebSocketSession session) {
        try {
            session.close(CloseStatus.SERVER_ERROR);
        } catch (IOException ignored) {
            // Already gone.
        }
    }
}
