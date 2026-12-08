package com.quizapp.backend.security;

import com.quizapp.backend.exception.RateLimitException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RateLimitsTest {
    @Test
    void enforcesIndependentWindowsAndReportsTimeToRetry() {
        Instant initial = Instant.parse("2026-01-01T00:00:00Z");
        Clock clock = mock(Clock.class);
        when(clock.instant()).thenReturn(initial);
        var limits = new RateLimits(clock);

        for (int hit = 0; hit < 5; hit++) {
            limits.require(RateLimits.Policy.LOGIN, "client");
        }
        var limited = assertThrows(RateLimitException.class, () -> limits.require(RateLimits.Policy.LOGIN, "client"));
        assertThat(limited.retryAfterSeconds()).isEqualTo(900);
        assertThatCode(() -> limits.require(RateLimits.Policy.LOGIN, "other")).doesNotThrowAnyException();
        assertThatCode(() -> limits.require(RateLimits.Policy.START, "client")).doesNotThrowAnyException();

        when(clock.instant()).thenReturn(initial.plusSeconds(900));
        limits.discardExpired();
        assertThatCode(() -> limits.require(RateLimits.Policy.LOGIN, "client")).doesNotThrowAnyException();
    }

    @Test
    void capsGuestStartAndAnswerSavesSeparately() {
        var limits = new RateLimits(Clock.systemUTC());
        for (int hit = 0; hit < 30; hit++) {
            limits.require(RateLimits.Policy.START, "client");
        }
        for (int hit = 0; hit < 120; hit++) {
            limits.require(RateLimits.Policy.SAVE, "attempt");
        }
        assertThrows(RateLimitException.class, () -> limits.require(RateLimits.Policy.START, "client"));
        assertThrows(RateLimitException.class, () -> limits.require(RateLimits.Policy.SAVE, "attempt"));
    }
}
