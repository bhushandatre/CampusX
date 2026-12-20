package com.campusx.realtime;

import com.campusx.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.net.URI;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RealtimeChatTest extends IntegrationTest {

    @LocalServerPort
    int port;

    @Test
    void ownerGetsANewMessagePushedOverTheWebSocket() throws Exception {
        String owner = tokenOfNewUser();
        String buyer = tokenOfNewUser();
        long ownerId = read(mockMvc.perform(get("/api/v1/users/me").header("Authorization", owner)).andReturn())
                .get("id").asLong();
        long listingId = read(mockMvc.perform(post("/api/v1/listings").header("Authorization", owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("type", "SALE", "title", "Desk lamp", "description", "LED",
                                "categoryId", 6, "price", 300))))
                .andReturn()).get("id").asLong();

        BlockingQueue<String> frames = new LinkedBlockingQueue<>();
        WebSocketSession ws = new StandardWebSocketClient().execute(new TextWebSocketHandler() {
            @Override
            protected void handleTextMessage(WebSocketSession session, TextMessage message) {
                frames.add(message.getPayload());
            }
        }, null, URI.create("ws://localhost:" + port + "/ws?token=" + owner.substring(7))).get(5, TimeUnit.SECONDS);
        Thread.sleep(1500);   // let this instance's broadcast consumer join its group

        mockMvc.perform(post("/api/v1/listings/" + listingId + "/messages").header("Authorization", buyer)
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("body", "Is it still there?"))))
                .andExpect(status().isCreated());

        String frame = frames.poll(10, TimeUnit.SECONDS);
        assertThat(frame).contains("\"type\":\"message\"").contains("Is it still there?");
        assertThat(ownerId).isPositive();
        ws.close();
    }

    @Test
    void handshakeWithoutAValidTokenIsRefused() {
        assertThatThrownBy(() -> new StandardWebSocketClient().execute(new TextWebSocketHandler(), null,
                URI.create("ws://localhost:" + port + "/ws?token=garbage")).get(5, TimeUnit.SECONDS))
                .isNotNull();
    }
}
