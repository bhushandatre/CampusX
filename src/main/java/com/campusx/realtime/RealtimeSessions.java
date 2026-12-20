package com.campusx.realtime;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The WebSocket connections open on THIS instance, by user id (a user may have several tabs or devices).
 * Sessions are wrapped in ConcurrentWebSocketSessionDecorator because two threads must never write to one
 * socket at the same time, and a slow client must not block the sender (buffer limit, then it is dropped).
 */
@Component
public class RealtimeSessions {

    private static final Logger log = LoggerFactory.getLogger(RealtimeSessions.class);

    private final Map<Long, Set<WebSocketSession>> byUser = new ConcurrentHashMap<>();

    public RealtimeSessions(MeterRegistry meters) {
        Gauge.builder("campusx.websocket.sessions", byUser, m -> m.values().stream().mapToInt(Set::size).sum())
                .description("Open WebSocket connections on this instance").register(meters);
    }

    WebSocketSession add(Long userId, WebSocketSession session) {
        WebSocketSession safe = new ConcurrentWebSocketSessionDecorator(session, 5_000, 64 * 1024);
        byUser.computeIfAbsent(userId, k -> ConcurrentHashMap.newKeySet()).add(safe);
        return safe;
    }

    void remove(Long userId, WebSocketSession session) {
        byUser.computeIfPresent(userId, (k, set) -> {
            set.removeIf(s -> s.getId().equals(session.getId()));
            return set.isEmpty() ? null : set;
        });
    }

    /** Sends to every open connection of the user on this instance; returns how many got it. */
    public int send(Long userId, String json) {
        Set<WebSocketSession> sessions = byUser.getOrDefault(userId, Set.of());
        int delivered = 0;
        for (WebSocketSession s : sessions) {
            try {
                if (s.isOpen()) {
                    s.sendMessage(new TextMessage(json));
                    delivered++;
                }
            } catch (IOException | IllegalStateException ex) {
                log.debug("Dropping WebSocket {} of user {}: {}", s.getId(), userId, ex.getMessage());
                remove(userId, s);
            }
        }
        return delivered;
    }
}
