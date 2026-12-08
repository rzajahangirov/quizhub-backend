package com.quizapp.backend.service;

import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class AttemptExpiryJob {
    private final AttemptService attempts;

    @Scheduled(fixedDelay = 15000)
    public void expire() {
        attempts.expireDue();
    }
}
