package com.campusx.auth;

import com.campusx.auth.dto.LoginRequest;
import com.campusx.auth.dto.RegisterRequest;
import com.campusx.auth.dto.TokenResponse;
import com.campusx.common.ApiException;
import com.campusx.user.Role;
import com.campusx.user.User;
import com.campusx.user.UserRepository;
import com.campusx.user.UserResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;

/**
 * Registration, login, token refresh and logout.
 * Refresh tokens are rotated: each /auth/refresh revokes the old token and issues a new one,
 * so a stolen refresh token stops working as soon as the real user refreshes.
 */
@Service
public class AuthService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final AuthProperties props;
    private final Clock clock;

    public AuthService(UserRepository userRepository, RefreshTokenRepository refreshTokenRepository,
                       PasswordEncoder passwordEncoder, JwtService jwtService, AuthProperties props, Clock clock) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.props = props;
        this.clock = clock;
    }

    @Transactional
    public UserResponse register(RegisterRequest request) {
        String email = normalize(request.email());
        if (!isCampusEmail(email)) {
            throw ApiException.badRequest("EMAIL_DOMAIN_NOT_ALLOWED",
                    "Only @" + props.allowedEmailDomain() + " email addresses can register");
        }
        if (userRepository.existsByEmail(email)) {
            throw ApiException.conflict("EMAIL_TAKEN", "An account with this email already exists");
        }
        // BCrypt adds a random salt and is deliberately slow, which makes brute force expensive.
        User user = new User(email, passwordEncoder.encode(request.password()), request.name().trim(), Role.USER);
        return UserResponse.from(userRepository.save(user));
    }

    @Transactional
    public TokenResponse login(LoginRequest request) {
        User user = userRepository.findByEmail(normalize(request.email()))
                .filter(u -> passwordEncoder.matches(request.password(), u.getPasswordHash()))
                // Same error for "no such user" and "wrong password" so attackers cannot probe emails.
                .orElseThrow(() -> ApiException.unauthorized("INVALID_CREDENTIALS", "Email or password is wrong"));
        return issueTokens(user);
    }

    @Transactional
    public TokenResponse refresh(String rawRefreshToken) {
        RefreshToken token = refreshTokenRepository.findByTokenHash(sha256(rawRefreshToken))
                .filter(t -> t.isUsable(clock.instant()))
                .orElseThrow(() -> ApiException.unauthorized("INVALID_REFRESH_TOKEN",
                        "Refresh token is expired, revoked or unknown"));
        token.revoke();   // dirty checking: Hibernate writes revoked = true at commit
        return issueTokens(token.getUser());
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        // Idempotent: logging out twice, or with an unknown token, still returns 204.
        refreshTokenRepository.findByTokenHash(sha256(rawRefreshToken)).ifPresent(RefreshToken::revoke);
    }

    /** Package-private so the unit test can check the rule directly. */
    boolean isCampusEmail(String email) {
        String domain = props.allowedEmailDomain().toLowerCase(Locale.ROOT);
        // endsWith("@" + domain) so that "x@evilcampus.edu" does not pass for "campus.edu".
        return email.endsWith("@" + domain);
    }

    private TokenResponse issueTokens(User user) {
        String rawRefresh = newRandomToken();
        Instant expiresAt = clock.instant().plus(props.refreshTokenTtl());
        refreshTokenRepository.save(new RefreshToken(user, sha256(rawRefresh), expiresAt));
        return new TokenResponse(jwtService.createAccessToken(user), rawRefresh, "Bearer",
                jwtService.accessTokenTtlSeconds());
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private static String newRandomToken() {
        byte[] bytes = new byte[32];   // 256 bits of randomness
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available in the JDK", e);
        }
    }
}
