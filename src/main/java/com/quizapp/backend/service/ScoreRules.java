package com.quizapp.backend.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class ScoreRules {
    private ScoreRules() {
    }

    public static Counts calculate(int score, int total, int unanswered) {
        if (total < 1 || score < 0 || unanswered < 0 || score > total - unanswered) {
            throw new IllegalArgumentException("Invalid score counts");
        }
        return new Counts(score, total - score - unanswered, unanswered, percent(score, total));
    }

    public static BigDecimal percent(int score, int total) {
        return BigDecimal.valueOf(score).movePointRight(2)
                .divide(BigDecimal.valueOf(total), 2, RoundingMode.HALF_UP);
    }

    public record Counts(int correct, int incorrect, int unanswered, BigDecimal percent) {
    }
}
