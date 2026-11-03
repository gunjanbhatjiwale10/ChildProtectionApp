package com.familyguard.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.Map;
import java.util.UUID;

@Service
public class JwtService {

    private final SecretKey secretKey;
    private final long accessTokenValidityMinutes;

    public JwtService(
        @Value("\${jwt.secret:familyguard-secret-signing-key-for-development-must-be-256-bits}") String secret,
        @Value("\${jwt.access-token-minutes:15}") long accessTokenValidityMinutes
    ) {
        this.secretKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.accessTokenValidityMinutes = accessTokenValidityMinutes;
    }

    public String generateAccessToken(UUID parentId, UUID familyId, String email, String role) {
        Instant now = Instant.now();
        Instant expiry = now.plus(accessTokenValidityMinutes, ChronoUnit.MINUTES);

        return Jwts.builder()
            .subject(parentId.toString())
            .claim("family_id", familyId.toString())
            .claim("email", email)
            .claim("role", role)
            .issuedAt(Date.from(now))
            .expiration(Date.from(expiry))
            .signWith(secretKey)
            .compact();
    }

    public String generateRefreshToken(UUID parentId, UUID familyId) {
        Instant now = Instant.now();
        Instant expiry = now.plus(30, ChronoUnit.DAYS);

        return Jwts.builder()
            .subject(parentId.toString())
            .claim("family_id", familyId.toString())
            .claim("type", "REFRESH")
            .issuedAt(Date.from(now))
            .expiration(Date.from(expiry))
            .signWith(secretKey)
            .compact();
    }

    public Claims validateAndExtractClaims(String token) {
        return Jwts.parser()
            .verifyWith(secretKey)
            .build()
            .parseSignedClaims(token)
            .getPayload();
    }
}
