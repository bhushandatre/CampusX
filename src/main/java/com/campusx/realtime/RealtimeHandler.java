package com.campusx.realtime;

import com.campusx.auth.AuthUser;
import com.campusx.auth.JwtService;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Map;

/**
 * /ws?token=<access JWT>. Browsers cannot set an Authorization header on a WebSocket, so the token comes
 * as a query parameter and is checked once, during the HTTP upgrade. The server only pushes; the client
 * sends nothing but pings.
 */
@Component
public class RealtimeHandler extends TextWebSocketHandler implements HandshakeInterceptor {

    private static final String USER_ID = "userId";

    private final JwtService jwtService;
    private final RealtimeSessions sessions;

    public RealtimeHandler(JwtService jwtService, RealtimeSessions sessions) {
        this.jwtService = jwtService;
        this.sessions = sessions;
    }

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler handler,
                                   Map<String, Object> attributes) {
        String token = UriComponentsBuilder.fromUri(request.getURI()).build().getQueryParams().getFirst("token");
        var user = token == null ? java.util.Optional.<AuthUser>empty() : jwtService.parse(token);
        user.ifPresent(u -> attributes.put(USER_ID, u.id()));
        if (user.isEmpty()) {
            response.setStatusCode(org.springframework.http.HttpStatus.UNAUTHORIZED);
        }
        return user.isPresent();
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler handler,
                               Exception exception) {
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        sessions.add((Long) session.getAttributes().get(USER_ID), session);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        // Clients only send "ping" to keep proxies from closing idle connections; nothing to do.
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        sessions.remove((Long) session.getAttributes().get(USER_ID), session);
    }
}
