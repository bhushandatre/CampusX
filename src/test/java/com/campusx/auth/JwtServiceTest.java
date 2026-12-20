package com.campusx.auth;

import com.campusx.user.Role;
import com.campusx.user.User;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Pure unit test: no Spring, a fixed Clock makes expiry deterministic. */
class JwtServiceTest {

    private static final String SECRET = "dGVzdC1zZWNyZXQtdGVzdC1zZWNyZXQtdGVzdC1zZWNyZXQtdGVzdC1zZWNyZXQ=";
    private static final Instant T0 = Instant.parse("2027-01-20T10:00:00Z");

    private final AuthProperties props = new AuthProperties("campus.edu", SECRET, Duration.ofMinutes(15), Duration.ofDays(7),
                false, java.util.List.of(), Duration.ofDays(1), Duration.ofMinutes(30));

    private User user() {
        User user = new User("a@campus.edu", "hash", "A", Role.USER);
        ReflectionTestUtils.setField(user, "id", 42L);
        return user;
    }

    @Test
    void createdTokenParsesBackToSameUser() {
        JwtService jwt = new JwtService(props, Clock.fixed(T0, ZoneOffset.UTC));
        String token = jwt.createAccessToken(user());

        AuthUser parsed = jwt.parse(token).orElseThrow();
        assertThat(parsed.id()).isEqualTo(42L);
        assertThat(parsed.email()).isEqualTo("a@campus.edu");
        assertThat(parsed.role()).isEqualTo(Role.USER);
        assertThat(jwt.accessTokenTtlSeconds()).isEqualTo(900);
    }

    @Test
    void tokenIsRejectedAfter15Minutes() {
        String token = new JwtService(props, Clock.fixed(T0, ZoneOffset.UTC)).createAccessToken(user());

        JwtService at14 = new JwtService(props, Clock.fixed(T0.plus(Duration.ofMinutes(14)), ZoneOffset.UTC));
        JwtService at16 = new JwtService(props, Clock.fixed(T0.plus(Duration.ofMinutes(16)), ZoneOffset.UTC));
        assertThat(at14.parse(token)).isPresent();
        assertThat(at16.parse(token)).isEmpty();
    }

    @Test
    void tamperedOrGarbageTokenIsRejected() {
        JwtService jwt = new JwtService(props, Clock.fixed(T0, ZoneOffset.UTC));
        String token = jwt.createAccessToken(user());
        String tampered = token.substring(0, token.length() - 2) + (token.endsWith("A") ? "BB" : "AA");

        assertThat(jwt.parse(tampered)).isEmpty();
        assertThat(jwt.parse("not-a-jwt")).isEmpty();
    }

    @Test
    void missingSecretFailsFast() {
        AuthProperties noSecret = new AuthProperties("campus.edu", "", Duration.ofMinutes(15), Duration.ofDays(7),
                false, java.util.List.of(), Duration.ofDays(1), Duration.ofMinutes(30));
        assertThatThrownBy(() -> new JwtService(noSecret, Clock.systemUTC()))
                .isInstanceOf(IllegalStateException.class);
    }
}
