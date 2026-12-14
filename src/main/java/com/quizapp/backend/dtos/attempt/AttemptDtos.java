package com.quizapp.backend.dtos.attempt;

import com.quizapp.backend.enums.AttemptStatus;
import com.quizapp.backend.entity.Attempt;
import com.quizapp.backend.dtos.product.TypedQuestion;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class AttemptDtos {
    private AttemptDtos() {
    }

    public record Start(@NotBlank @Size(min = 2, max = 100) String playerName, @Size(max = 72) String accessPassword) {
        public Start {
            playerName = playerName == null ? null : playerName.strip();
        }
    }

    public record Flag(@NotNull Boolean flagged) {
    }

    public record Preview(String title, String description, String category, long questionCount,
                          Integer timeLimitSec, boolean showLeaderboard, boolean showAnswerReview, boolean passwordRequired, boolean integrityEnabled) {
    }

    public record QuizSnapshot(String title, String category, int totalQuestions,
                               Integer timeLimitSec, boolean showLeaderboard, boolean showAnswerReview, boolean integrityEnabled, boolean flagsEnabled) {
    }

    public record Choice(UUID id, String text) {
    }

    public record Question(UUID id, String text, int position, List<Choice> options, UUID selectedOptionId,
                           TypedQuestion.Type type, Integer points, String unit, TypedQuestion.Answer answer,
                           boolean flagged, List<Choice> left, List<Choice> right, UUID mediaId, Feedback feedback) {
    }

    public record Started(UUID attemptId, String attemptToken, Instant serverTime, Instant expiresAt,
                          QuizSnapshot quiz, List<Question> questions) {
    }

    public record Progress(UUID attemptId, AttemptStatus status, Instant serverTime, Instant expiresAt,
                           QuizSnapshot quiz, int answeredCount, int totalQuestions, List<Question> questions) {
    }

    public record Feedback(boolean correct, String explanation) {}

    public record Saved(boolean saved, int answeredCount, int totalQuestions, Feedback feedback) {
    }

    public record Review(UUID questionId, String text, List<Choice> options,
                         UUID selectedOptionId, UUID correctOptionId, String explanation, boolean correct,
                         TypedQuestion.Type type, TypedQuestion.Answer answer, TypedQuestion key,
                         BigDecimal earnedPoints, int maxPoints, String feedback) {
    }

    public record Result(UUID attemptId, AttemptStatus status, int score, int totalQuestions,
                         BigDecimal percent, int correctCount, int incorrectCount, int unansweredCount,
                         Integer durationSec, Instant finishedAt, List<Review> review, BigDecimal earnedPoints, int maxPoints,
                         int partialCount, int pendingManualCount, Boolean passed, Attempt.GradingStatus gradingStatus, Instant reviewReleaseAt) {
    }
}
