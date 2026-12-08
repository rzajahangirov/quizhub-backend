package com.quizapp.backend.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

@Service
public class JwtService {
    private static final String ISSUER = "quizhub";
    private static final String AUDIENCE = "quizhub-api";

    private final Clock clock;
    private final Duration lifetime;
    private final SecretKey key;
    private final JwtParser parser;

    public JwtService(Clock clock, @Value("${app.jwt.secret}") String secret,
                      @Value("${app.jwt.access-lifetime:PT15M}") Duration lifetime) {
        this.clock = clock;
        this.lifetime = lifetime;
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.parser = Jwts.parser().verifyWith(key)
                .requireIssuer(ISSUER).requireAudience(AUDIENCE)
                .clock(() -> Date.from(clock.instant()))
                .build();
    }

    public String issue(UUID teacherId) {
        Instant now = clock.instant();
        return Jwts.builder().issuer(ISSUER).audience().add(AUDIENCE).and()
                .subject(teacherId.toString()).issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(lifetime)))
                .signWith(key, Jwts.SIG.HS256).compact();
    }

    public UUID teacherId(String token) {
        var signed = parser.parseSignedClaims(token);
        if (!Jwts.SIG.HS256.getId().equals(signed.getHeader().getAlgorithm())) {
            throw new JwtException("Unsupported access token algorithm");
        }
        Claims claims = signed.getPayload();
        if (claims.getExpiration() == null || claims.getSubject() == null) {
            throw new JwtException("Missing required access token claims");
        }
        return UUID.fromString(claims.getSubject());
    }

    public long lifetimeSeconds() {
        return lifetime.toSeconds();
    }
}
