package com.quizapp.backend.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class AttemptExpiryJob {
    private final AttemptService attempts;

    @Scheduled(fixedDelay = 15000)
    public void expire() {
        int count = attempts.expireDue();
        if (count > 0) {
            log.info("Settled {} expired attempts", count);
        }
    }
}
