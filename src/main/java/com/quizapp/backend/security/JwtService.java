package com.quizapp.backend.security;

import com.quizapp.backend.enums.UserRole;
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
        return issue(teacherId, UserRole.TEACHER);
    }

    public String issue(UUID accountId, UserRole role) {
        return issue(accountId, role, 0);
    }

    public String issue(UUID accountId, UserRole role, long authVersion) {
        Instant now = clock.instant();
        return Jwts.builder().issuer(ISSUER).audience().add(AUDIENCE).and()
                .subject(accountId.toString()).claim("role", role.name()).claim("authVersion", authVersion).issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(lifetime)))
                .signWith(key, Jwts.SIG.HS256).compact();
    }

    public UUID teacherId(String token) {
        Identity actor = identity(token);
        if (actor.role() != UserRole.TEACHER) {
            throw new JwtException("Expected teacher access token");
        }
        return actor.id();
    }

    public Identity identity(String token) {
        var signed = parser.parseSignedClaims(token);
        if (!Jwts.SIG.HS256.getId().equals(signed.getHeader().getAlgorithm())) {
            throw new JwtException("Unsupported access token algorithm");
        }
        Claims claims = signed.getPayload();
        if (claims.getExpiration() == null || claims.getSubject() == null) {
            throw new JwtException("Missing required access token claims");
        }
        String role = claims.get("role", String.class);
        // Tokens issued before the v2 cutover belong exclusively to teachers.
        Long authVersion = claims.get("authVersion", Long.class);
        return new Identity(UUID.fromString(claims.getSubject()), role == null ? UserRole.TEACHER : UserRole.valueOf(role),
                authVersion == null ? 0 : authVersion);
    }

    public record Identity(UUID id, UserRole role, long authVersion) {}

    public long lifetimeSeconds() {
        return lifetime.toSeconds();
    }
}
