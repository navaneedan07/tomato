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
import com.tomato.security.UserPrincipal;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.data.redis.core.script.RedisScript;
import java.time.Instant;

@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);

    private static final RedisScript<Long> COUNT = RedisScript.of("""
            local n = redis.call('INCR',KEYS[1])
            if n == 1 then redis.call('EXPIRE',KEYS[1],65) end
            return n
            """, Long.class);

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
                || path.startsWith("/api/payments/webhook");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        var auth = SecurityContextHolder.getContext().getAuthentication();
        String identity = auth != null && auth.getPrincipal() instanceof UserPrincipal user
                ? "user:" + user.getUserId() : "ip:" + request.getRemoteAddr();
        int limit = switch (path) {
            case "/api/support/ask" -> 10;
            case "/api/eval/actors" -> 20;
            case "/api/demo/start" -> 3;
            default -> properties.getRateLimit().getRequestsPerMinute();
        };
        long seconds = Instant.now().getEpochSecond();
        String key = "rl:" + limit + ":" + identity + ":" + seconds / 60;
        try {
            Long count = redisTemplate.execute(COUNT, java.util.List.of(key));
            if (count != null && count > limit) {
                response.setStatus(429);
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                response.setHeader("Retry-After", Long.toString(60 - seconds % 60));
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

}
