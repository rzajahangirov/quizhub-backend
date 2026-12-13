package com.quizapp.backend.security;

import com.quizapp.backend.exception.RateLimitException;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class RateLimits {
    private static final int MAX_BUCKETS = 50_000;

    private final Clock clock;
    private final Map<Key, Window> buckets = new HashMap<>();

    public synchronized void require(Policy policy, String identity) {
        var key = new Key(policy, identity);
        Instant now = clock.instant();
        Window current = buckets.get(key);
        if (current == null || !now.isBefore(current.endsAt())) {
            if (current == null && buckets.size() >= MAX_BUCKETS) {
                discardExpired();
                if (buckets.size() >= MAX_BUCKETS) {
                    throw new RateLimitException(60);
                }
            }
            buckets.put(key, new Window(1, now.plus(policy.duration)));
        } else if (current.hits() >= policy.capacity) {
            long millis = Duration.between(now, current.endsAt()).toMillis();
            throw new RateLimitException(Math.max(1, (millis + 999) / 1000));
        } else {
            buckets.put(key, new Window(current.hits() + 1, current.endsAt()));
        }
    }

    @Scheduled(fixedDelay = 60_000)
    public synchronized void discardExpired() {
        Instant now = clock.instant();
        buckets.values().removeIf(window -> !now.isBefore(window.endsAt()));
    }

    public enum Policy {
        LOGIN(5, Duration.ofMinutes(15)),
        START(30, Duration.ofMinutes(1)),
        SAVE(120, Duration.ofMinutes(1)),
        AI_ADVICE(6, Duration.ofMinutes(1));

        private final int capacity;
        private final Duration duration;

        Policy(int capacity, Duration duration) {
            this.capacity = capacity;
            this.duration = duration;
        }
    }

    private record Key(Policy policy, String identity) {
    }

    private record Window(int hits, Instant endsAt) {
    }
}
