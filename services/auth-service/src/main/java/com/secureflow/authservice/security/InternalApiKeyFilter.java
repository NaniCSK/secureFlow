package com.secureflow.authservice.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@Component
public class InternalApiKeyFilter extends OncePerRequestFilter {

    private final byte[] expectedSecret;

    public InternalApiKeyFilter(
            @Value("${secureflow.internal.api-secret}") String secret
    ) {
        this.expectedSecret = secret.getBytes(StandardCharsets.UTF_8);
    }
    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return true;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/internal/users/");
    }


    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {

        String suppliedSecret = request.getHeader("X-Internal-API-Key");

        if (suppliedSecret == null ||
                !MessageDigest.isEqual(
                        expectedSecret,
                        suppliedSecret.getBytes(StandardCharsets.UTF_8)
                )) {

            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/json");
            response.setCharacterEncoding("UTF-8");

            response.getWriter().write(
                    "{\"status\":401,\"error\":\"Unauthorized\",\"message\":\"Invalid internal API credentials\"}"
            );

            return;
        }

        filterChain.doFilter(request, response);
    }

}