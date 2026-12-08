package com.quizapp.backend.service;

import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class RefreshTokenCleanup {
    private final RefreshTokenService tokens;

    @Scheduled(fixedDelay = 60_000)
    public void removeExpired() {
        tokens.removeExpired();
    }
}
