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
    private final boolean trustForwardedFor;
    private static final long WINDOW_SECONDS = 60;
    private static final int MAX_TRACKED_CLIENTS = 10_000;

    private final Map<String, RequestCounter> clients =
            new ConcurrentHashMap<>();

    public RateLimitFilter(
            @Value("${gateway.rate-limit.max-requests:300}") int maxRequests,
            @Value("${gateway.rate-limit.trust-forwarded-for:false}") boolean trustForwardedFor
    ) {
        this.maxRequests = maxRequests;
        this.trustForwardedFor = trustForwardedFor;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {

        String clientIp = getClientIp(request);

        // Forget clients whose window has passed, so many distinct IPs can't fill the memory.
        if (clients.size() > MAX_TRACKED_CLIENTS) {
            long now = Instant.now().getEpochSecond();
            clients.values().removeIf(c -> now - c.windowStart >= WINDOW_SECONDS);
        }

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

    /**
     * The client to count requests for.
     *
     * X-Forwarded-For is written by the client first, so its first entry can be anything: trusting it
     * would let a caller dodge the limit by sending a new fake IP with every request. Only when our own
     * reverse proxy (nginx in front of the gateway) is the caller do we use the LAST entry, which that
     * proxy appended from the real connection. Otherwise the TCP peer address is used.
     */
    String getClientIp(HttpServletRequest request) {

        String forwardedFor = request.getHeader("X-Forwarded-For");

        if (trustForwardedFor && forwardedFor != null && !forwardedFor.isBlank()) {
            String[] hops = forwardedFor.split(",");
            return hops[hops.length - 1].trim();
        }

        return request.getRemoteAddr();
    }

    private static class RequestCounter {

        private long windowStart =
                Instant.now().getEpochSecond();

        private int count = 0;
    }
}