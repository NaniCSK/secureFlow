package com.secureflow.authservice.service;

import com.secureflow.authservice.entity.RefreshToken;
import com.secureflow.authservice.repository.RefreshTokenRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.UUID;

@Service
public class RefreshTokenService {

    private final RefreshTokenRepository refreshTokenRepository;
    private final long refreshTokenExpiration;

    public RefreshTokenService(
            RefreshTokenRepository refreshTokenRepository,
            @Value("${refresh-token.expiration}") long refreshTokenExpiration) {

        this.refreshTokenRepository = refreshTokenRepository;
        this.refreshTokenExpiration = refreshTokenExpiration;

    }

    public RefreshToken generateRefreshToken(UUID id) {

        RefreshToken refreshToken = new RefreshToken();
        refreshToken.setToken(UUID.randomUUID().toString());
        refreshToken.setUserId(id);
        // refresh-token.expiration is in milliseconds (like jwt.expiration).
        // It used to be passed to plusSeconds, which made 7 days into ~19 years.
        refreshToken.setExpiresAt(
                Instant.now().plusMillis(refreshTokenExpiration)
        );
        refreshToken.setRevoked(false);
        return refreshTokenRepository.save(refreshToken);

    }

    public RefreshToken verifyExpiration(RefreshToken refreshToken) {

        if(refreshToken.getExpiresAt().isBefore(Instant.now())) {
            refreshToken.setRevoked(true);
            refreshTokenRepository.save(refreshToken);

            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Refresh token expired");
        }

        if(refreshToken.isRevoked()){
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Refresh token revoked");
        }
        return refreshToken;

    }

    public RefreshToken rotateRefreshToken(String tokenValue) {

        RefreshToken oldToken = refreshTokenRepository
                .findByToken(tokenValue)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Refresh token not found"));
        verifyExpiration(oldToken);
        oldToken.setRevoked(true);
        refreshTokenRepository.save(oldToken);
        return generateRefreshToken(oldToken.getUserId());

    }

    public void revokeRefreshToken(String refreshToken) {

        RefreshToken token = refreshTokenRepository.findByToken(refreshToken).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Refresh token not found"));
        token.setRevoked(true);
        refreshTokenRepository.save(token);

    }

}
