package com.quizapp.backend.security;

import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {
    @Test
    void validatesSubjectAndRejectsExpiredOrDifferentlySignedTokens() {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        String key = UUID.randomUUID().toString();
        Clock initial = Clock.fixed(now, ZoneOffset.UTC);
        JwtService jwt = new JwtService(initial, key, Duration.ofMinutes(15));
        UUID teacher = UUID.randomUUID();
        String token = jwt.issue(teacher);
        assertThat(jwt.teacherId(token)).isEqualTo(teacher);
        JwtService later = new JwtService(Clock.fixed(now.plusSeconds(901), ZoneOffset.UTC), key, Duration.ofMinutes(15));
        JwtService other = new JwtService(initial, UUID.randomUUID().toString(), Duration.ofMinutes(15));
        assertThatThrownBy(() -> later.teacherId(token)).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> other.teacherId(token)).isInstanceOf(JwtException.class);
    }
}
