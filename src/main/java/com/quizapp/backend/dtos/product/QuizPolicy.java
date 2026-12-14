package com.quizapp.backend.dtos.product;

import com.quizapp.backend.entity.QuizVersion;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record QuizPolicy(Visibility visibility, Mode mode, Difficulty difficulty, String language,
                         String availableFrom, String availableUntil, Review reviewPolicy, Close closePolicy,
                         BigDecimal passingPercent, Integer attemptLimit, Integer poolSize,
                         boolean rankedEnabled, boolean integrityEnabled, boolean ratingsEnabled,
                         List<String> tags, boolean passwordRequired, boolean practiceFeedback) {
    public QuizPolicy {
        tags = List.copyOf(tags);
    }

    public static QuizPolicy of(QuizVersion version) {
        if (version.getProductSettings() != null) {
            return version.getProductSettings();
        }
        return new QuizPolicy(Visibility.UNLISTED, Mode.ASSESSMENT, Difficulty.MEDIUM, "AZ",
                null, null, version.isShowAnswerReview() ? Review.IMMEDIATE : Review.NEVER, Close.SOFT,
                null, null, null, false, false, false, List.of(), false, false);
    }

    public Instant opens() {
        return availableFrom == null ? null : Instant.parse(availableFrom);
    }

    public Instant closes() {
        return availableUntil == null ? null : Instant.parse(availableUntil);
    }

    public enum Visibility { UNLISTED, PUBLIC, CLASSROOM }
    public enum Mode { ASSESSMENT, PRACTICE }
    public enum Difficulty { EASY, MEDIUM, HARD }
    public enum Review { IMMEDIATE, AFTER_CLOSE, NEVER }
    public enum Close { SOFT, HARD }
}
