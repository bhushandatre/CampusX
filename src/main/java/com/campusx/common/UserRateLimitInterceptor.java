package com.campusx.common;

import com.campusx.auth.AuthUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import tools.jackson.databind.json.JsonMapper;

/**
 * Per-user limit on /api/** for signed-in users, after authentication (it needs the user id).
 * The per-IP filter runs first and protects against anonymous floods; this one stops one account from
 * hogging the API, even when it spreads requests over many IPs.
 *
 * Every answer carries X-RateLimit-Limit and X-RateLimit-Remaining so well-behaved clients can slow down;
 * a 429 also carries Retry-After (seconds).
 */
@Component
public class UserRateLimitInterceptor implements HandlerInterceptor {

    private final TokenBucket bucket;
    private final RateLimitProperties props;
    private final JsonMapper jsonMapper;

    public UserRateLimitInterceptor(TokenBucket bucket, RateLimitProperties props, JsonMapper jsonMapper) {
        this.bucket = bucket;
        this.props = props;
        this.jsonMapper = jsonMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof AuthUser user)) {
            return true;
        }
        TokenBucket.Result result = bucket.take("rl:tb:user:" + user.id(), props.userBurst(), props.userRefillPerSecond());
        response.setHeader("X-RateLimit-Limit", String.valueOf(props.userBurst()));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(result.remaining()));
        if (result.allowed()) {
            return true;
        }
        long seconds = Math.max(1, (result.retryAfterMillis() + 999) / 1000);
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader("Retry-After", String.valueOf(seconds));
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        jsonMapper.writeValue(response.getOutputStream(),
                ApiError.of("RATE_LIMITED", "You are sending requests too fast. Try again in " + seconds + " s"));
        return false;
    }
}
