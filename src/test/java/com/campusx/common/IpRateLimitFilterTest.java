package com.campusx.common;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class IpRateLimitFilterTest {

    private final RateLimiter limiter = mock(RateLimiter.class);
    private final IpRateLimitFilter filter =
            new IpRateLimitFilter(limiter, new RateLimitProperties(100, 10, 120, 2), JsonMapper.builder().findAndAddModules().build());

    private MockHttpServletRequest request() {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/listings");
        req.setRemoteAddr("10.0.0.7");
        return req;
    }

    @Test
    void passesWhenUnderLimit() throws Exception {
        when(limiter.tryAcquire(eq("rl:ip:10.0.0.7"), eq(100), eq(Duration.ofMinutes(1)))).thenReturn(true);
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request(), new MockHttpServletResponse(), chain);
        assertThat(chain.getRequest()).isNotNull();   // request reached the next filter
    }

    @Test
    void returns429WithErrorShapeWhenOverLimit() throws Exception {
        when(limiter.tryAcquire(eq("rl:ip:10.0.0.7"), eq(100), eq(Duration.ofMinutes(1)))).thenReturn(false);
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse res = new MockHttpServletResponse();

        filter.doFilter(request(), res, chain);

        assertThat(res.getStatus()).isEqualTo(429);
        assertThat(res.getHeader("Retry-After")).isEqualTo("60");
        assertThat(res.getContentAsString()).contains("\"code\":\"RATE_LIMITED\"");
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void ignoresNonApiPaths() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/actuator/health");
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(req, new MockHttpServletResponse(), chain);
        assertThat(chain.getRequest()).isNotNull();
    }
}
