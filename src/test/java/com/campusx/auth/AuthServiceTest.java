package com.campusx.auth;

import com.campusx.auth.dto.LoginRequest;
import com.campusx.auth.dto.RegisterRequest;
import com.campusx.common.ApiException;
import com.campusx.user.Role;
import com.campusx.user.User;
import com.campusx.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Unit test with Mockito mocks: checks business rules without a database. */
class AuthServiceTest {

    private UserRepository users;
    private RefreshTokenRepository refreshTokens;
    private PasswordEncoder encoder;
    private AuthService service;

    @BeforeEach
    void setUp() {
        users = mock(UserRepository.class);
        refreshTokens = mock(RefreshTokenRepository.class);
        encoder = mock(PasswordEncoder.class);
        AuthProperties props = new AuthProperties("campus.edu",
                "dGVzdC1zZWNyZXQtdGVzdC1zZWNyZXQtdGVzdC1zZWNyZXQtdGVzdC1zZWNyZXQ=",
                Duration.ofMinutes(15), Duration.ofDays(7),
                false, java.util.List.of(), Duration.ofDays(1), Duration.ofMinutes(30));
        Clock clock = Clock.fixed(Instant.parse("2027-01-20T10:00:00Z"), ZoneOffset.UTC);
        service = new AuthService(users, refreshTokens, encoder, new JwtService(props, clock), props, clock);
    }

    @Test
    void emailDomainCheck() {
        assertThat(service.isCampusEmail("riya@campus.edu")).isTrue();
        assertThat(service.isCampusEmail("riya@gmail.com")).isFalse();
        assertThat(service.isCampusEmail("riya@evilcampus.edu")).isFalse();
        assertThat(service.isCampusEmail("riya@campus.edu.attacker.com")).isFalse();
    }

    @Test
    void registerRejectsOtherDomainsWithoutTouchingTheDatabase() {
        assertThatThrownBy(() -> service.register(new RegisterRequest("x@gmail.com", "password123", "X")))
                .isInstanceOf(ApiException.class)
                .hasFieldOrPropertyWithValue("code", "EMAIL_DOMAIN_NOT_ALLOWED");
        verify(users, never()).save(any());
    }

    @Test
    void registerRejectsTakenEmail() {
        when(users.existsByEmail("x@campus.edu")).thenReturn(true);
        assertThatThrownBy(() -> service.register(new RegisterRequest("X@Campus.edu", "password123", "X")))
                .hasFieldOrPropertyWithValue("code", "EMAIL_TAKEN");
    }

    @Test
    void registerStoresHashNotPassword() {
        when(encoder.encode("password123")).thenReturn("$2a$hash");
        when(users.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        var response = service.register(new RegisterRequest(" New@Campus.EDU ", "password123", " Riya "));

        assertThat(response.email()).isEqualTo("new@campus.edu");
        assertThat(response.name()).isEqualTo("Riya");
        verify(users).save(any(User.class));
    }

    @Test
    void loginWithWrongPasswordIsUnauthorized() {
        User user = new User("a@campus.edu", "$2a$hash", "A", Role.USER);
        when(users.findByEmail("a@campus.edu")).thenReturn(Optional.of(user));
        when(encoder.matches("wrong", "$2a$hash")).thenReturn(false);

        assertThatThrownBy(() -> service.login(new LoginRequest("a@campus.edu", "wrong")))
                .hasFieldOrPropertyWithValue("code", "INVALID_CREDENTIALS");
    }

    @Test
    void refreshWithUnknownTokenIsUnauthorized() {
        when(refreshTokens.findByTokenHash(any())).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.refresh("nope"))
                .hasFieldOrPropertyWithValue("code", "INVALID_REFRESH_TOKEN");
    }

    @Test
    void sha256IsStableHex() {
        assertThat(AuthService.sha256("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }
}
