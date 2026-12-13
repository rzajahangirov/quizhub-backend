package com.quizapp.backend.dtos.analytics;

import com.quizapp.backend.enums.AttemptStatus;
import com.quizapp.backend.payloads.PaginationPayload;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class AnalyticsDtos {
    private AnalyticsDtos() {
    }

    public record ResultRow(UUID attemptId, String playerName, AttemptStatus status, int score, int totalQuestions,
                            int durationSec, Instant startedAt, Instant finishedAt) {
    }

    public record Summary(long completedAttempts, Integer bestScore, BigDecimal averagePercent) {
    }

    public record Results(UUID versionId, PaginationPayload<ResultRow> page, Summary summary) {
    }

    public record Distribution(long below50, long from50Below80, long atLeast80) {
    }

    public record QuestionStats(UUID questionId, String text, int position, long incorrectOrBlank,
                                long completedAttempts, BigDecimal errorPercent) {
    }

    public record Stats(UUID versionId, Summary summary, Distribution distribution, List<QuestionStats> hardest) {
    }

    public record LeaderboardEntry(int rank, String playerName, int score, int totalQuestions, Instant finishedAt,
                                   BigDecimal earnedPoints, Integer maxPoints) {
    }
}
