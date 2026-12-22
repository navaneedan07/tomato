package com.tomato.common.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.common.response.ErrorResponse;
import com.tomato.config.AppProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;

@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);

    private final AppProperties properties;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public RateLimitFilter(AppProperties properties, StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        this.properties = properties;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!properties.getRateLimit().isEnabled()) {
            return true;
        }
        String path = request.getRequestURI();
        return path.startsWith("/actuator/")
                || path.startsWith("/docs")
                || path.startsWith("/swagger-ui")
                || path.startsWith("/v3/api-docs")
                || path.startsWith("/api/eval/")
                || path.startsWith("/api/payments/webhook");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String key = resolveRateLimitKey(request);
        int limit = properties.getRateLimit().getRequestsPerMinute();
        try {
            Long count = redisTemplate.opsForValue().increment(key);
            if (count != null && count == 1L) {
                redisTemplate.expire(key, Duration.ofSeconds(60));
            }
            if (count != null && count > limit) {
                response.setStatus(429);
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                response.setHeader("Retry-After", "60");
                ErrorResponse body = ErrorResponse.of(429, "TOO_MANY_REQUESTS",
                        "Rate limit exceeded. Try again shortly.", request.getRequestURI());
                objectMapper.writeValue(response.getWriter(), body);
                return;
            }
        } catch (Exception ex) {
            log.warn("Rate limiter bypassed due to Redis error: {}", ex.getMessage());
        }
        filterChain.doFilter(request, response);
    }

    private String resolveRateLimitKey(HttpServletRequest request) {
        long minuteBucket = Instant.now().getEpochSecond() / 60;
        String auth = request.getHeader("Authorization");
        String identity = (auth != null && auth.length() > 16)
                ? Integer.toHexString(auth.hashCode())
                : request.getRemoteAddr();
        return "rl:" + identity + ":" + minuteBucket;
    }
}
