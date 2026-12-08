package com.quizapp.backend.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;

@Component
public class RefreshCookies {
    public static final String NAME = "quizhub_refresh";
    private static final String PATH = "/api/v1/auth";

    private final Clock clock;
    private final boolean secure;
    private final Set<String> allowedOrigins;

    public RefreshCookies(Clock clock, @Value("${app.auth.cookie-secure:true}") boolean secure,
                          @Value("${app.cors.allowed-origins}") String[] origins) {
        this.clock = clock;
        this.secure = secure;
        this.allowedOrigins = Set.of(origins);
    }

    public void requireTrustedOrigin(String origin) {
        if (origin == null || !allowedOrigins.contains(origin)) {
            throw new AccessDeniedException("Untrusted cookie request origin");
        }
    }

    public ResponseCookie session(String token, Instant expiresAt) {
        var age = Duration.between(clock.instant(), expiresAt);
        return cookie(token, age.isNegative() ? Duration.ZERO : age);
    }

    public ResponseCookie clear() {
        return cookie("", Duration.ZERO);
    }

    private ResponseCookie cookie(String token, Duration age) {
        return ResponseCookie.from(NAME, token).path(PATH).httpOnly(true)
                .secure(secure).sameSite("Strict").maxAge(age).build();
    }
}
