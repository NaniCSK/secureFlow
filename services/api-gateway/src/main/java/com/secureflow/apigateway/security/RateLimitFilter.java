package com.secureflow.apigateway.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.http.HttpStatus;

import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private final int maxRequests;
    private static final long WINDOW_SECONDS = 60;

    private final Map<String, RequestCounter> clients =
            new ConcurrentHashMap<>();

    public RateLimitFilter(
            @Value("${gateway.rate-limit.max-requests:300}") int maxRequests
    ) {
        this.maxRequests = maxRequests;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {

        String clientIp = getClientIp(request);

        RequestCounter counter = clients.computeIfAbsent(
                clientIp,
                key -> new RequestCounter()
        );

        synchronized (counter) {

            long currentTime = Instant.now().getEpochSecond();

            if (currentTime - counter.windowStart >= WINDOW_SECONDS) {
                counter.windowStart = currentTime;
                counter.count = 0;
            }

            counter.count++;

            if (counter.count > maxRequests) {

                response.setStatus(
                        HttpStatus.TOO_MANY_REQUESTS.value()
                );

                response.setContentType("application/json");

                response.getWriter().write("""
                        {
                            "status": 429,
                            "error": "Too Many Requests",
                            "message": "Rate limit exceeded. Try again later."
                        }
                        """);

                return;
            }
        }

        filterChain.doFilter(request, response);
    }

    private String getClientIp(HttpServletRequest request) {

        String forwardedFor =
                request.getHeader("X-Forwarded-For");

        if (forwardedFor != null && !forwardedFor.isBlank()) {
            return forwardedFor.split(",")[0].trim();
        }

        return request.getRemoteAddr();
    }

    private static class RequestCounter {

        private long windowStart =
                Instant.now().getEpochSecond();

        private int count = 0;
    }
}