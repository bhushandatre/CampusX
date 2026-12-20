package com.campusx.auth;

import com.campusx.auth.AccountToken.Purpose;
import com.campusx.auth.dto.RegisterRequest;
import com.campusx.auth.dto.TokenResponse;
import com.campusx.common.ApiException;
import com.campusx.common.RateLimiter;
import com.campusx.mail.Emails;
import com.campusx.user.User;
import com.campusx.user.UserRepository;
import com.campusx.user.UserResponse;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.util.Locale;

/**
 * Email verification and password reset, both built on one-time tokens sent by email.
 *
 * Security choices worth explaining in an interview:
 * - Tokens are 256 random bits; only SHA-256(token) is stored; each works once and expires.
 * - "Forgot password" and "resend verification" always answer 202, whether or not the email exists,
 *   so the endpoints cannot be used to discover who has an account. They are also rate limited per email.
 * - A password reset revokes every refresh token: a thief who had a session is logged out.
 */
@Service
public class AccountService {

    private static final int EMAILS_PER_HOUR = 3;

    private final AuthService authService;
    private final UserRepository users;
    private final AccountTokenRepository tokens;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwordEncoder;
    private final AuthProperties props;
    private final Emails emails;
    private final ApplicationEventPublisher events;
    private final RateLimiter rateLimiter;
    private final Clock clock;

    public AccountService(AuthService authService, UserRepository users, AccountTokenRepository tokens,
                          RefreshTokenRepository refreshTokens, PasswordEncoder passwordEncoder, AuthProperties props,
                          Emails emails, ApplicationEventPublisher events, RateLimiter rateLimiter, Clock clock) {
        this.authService = authService;
        this.users = users;
        this.tokens = tokens;
        this.refreshTokens = refreshTokens;
        this.passwordEncoder = passwordEncoder;
        this.props = props;
        this.emails = emails;
        this.events = events;
        this.rateLimiter = rateLimiter;
        this.clock = clock;
    }

    /** Creates the account and, if verification is on, emails the link in the same transaction. */
    @Transactional
    public UserResponse register(RegisterRequest request) {
        UserResponse created = authService.register(request);
        if (props.requireEmailVerification()) {
            sendVerification(users.getReferenceById(created.id()));
        }
        return created;
    }

    @Transactional
    public void resendVerification(String email) {
        users.findByEmail(normalize(email))
                .filter(u -> !u.isEmailVerified())
                .filter(u -> withinEmailLimit("verify", u.getEmail()))
                .ifPresent(this::sendVerification);
    }

    /** Opening the emailed link verifies the address and logs the user in. */
    @Transactional
    public TokenResponse verifyEmail(String rawToken) {
        AccountToken token = useToken(rawToken, Purpose.VERIFY_EMAIL);
        token.getUser().markEmailVerified();
        return authService.issueTokens(token.getUser());
    }

    @Transactional
    public void forgotPassword(String email) {
        users.findByEmail(normalize(email))
                .filter(u -> !u.isBanned())
                .filter(u -> withinEmailLimit("reset", u.getEmail()))
                .ifPresent(u -> {
                    String raw = newToken(u, Purpose.RESET_PASSWORD, props.resetTokenTtl());
                    events.publishEvent(emails.resetPassword(u.getEmail(), u.getName(), raw));
                });
    }

    @Transactional
    public void resetPassword(String rawToken, String newPassword) {
        AccountToken token = useToken(rawToken, Purpose.RESET_PASSWORD);
        User user = token.getUser();
        user.changePassword(passwordEncoder.encode(newPassword));
        user.markEmailVerified();   // they proved they can read the inbox
        refreshTokens.revokeAllForUser(user.getId());
    }

    private void sendVerification(User user) {
        String raw = newToken(user, Purpose.VERIFY_EMAIL, props.verifyTokenTtl());
        events.publishEvent(emails.verify(user.getEmail(), user.getName(), raw));
    }

    private String newToken(User user, Purpose purpose, Duration ttl) {
        String raw = AuthService.newRandomToken();
        tokens.save(new AccountToken(user, purpose, AuthService.sha256(raw), clock.instant().plus(ttl)));
        return raw;
    }

    private AccountToken useToken(String rawToken, Purpose purpose) {
        AccountToken token = tokens.findByTokenHash(AuthService.sha256(rawToken))
                .filter(t -> t.isUsable(purpose, clock.instant()))
                .orElseThrow(() -> ApiException.badRequest("INVALID_LINK",
                        "This link is invalid, already used or expired. Ask for a new one."));
        token.use(clock.instant());
        return token;
    }

    private boolean withinEmailLimit(String kind, String email) {
        return rateLimiter.tryAcquire("rl:email:" + kind + ":" + email, EMAILS_PER_HOUR, Duration.ofHours(1));
    }

    private static String normalize(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }
}
