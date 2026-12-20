package com.campusx.common;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Duration;

/**
 * 100 requests per minute per client IP on /api/**, checked before security so that floods of
 * unauthenticated requests are also limited. Behind Nginx, getRemoteAddr() is the real client IP
 * because server.forward-headers-strategy=framework reads X-Forwarded-For.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class IpRateLimitFilter extends OncePerRequestFilter {

    private final RateLimiter rateLimiter;
    private final RateLimitProperties props;
    private final JsonMapper jsonMapper;

    public IpRateLimitFilter(RateLimiter rateLimiter, RateLimitProperties props, JsonMapper jsonMapper) {
        this.rateLimiter = rateLimiter;
        this.props = props;
        this.jsonMapper = jsonMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String key = "rl:ip:" + request.getRemoteAddr();
        if (!rateLimiter.tryAcquire(key, props.requestsPerMinutePerIp(), Duration.ofMinutes(1))) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setHeader("Retry-After", "60");
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            jsonMapper.writeValue(response.getOutputStream(),
                    ApiError.of("RATE_LIMITED", "Too many requests from this IP, try again in a minute"));
            return;
        }
        chain.doFilter(request, response);
    }
}
