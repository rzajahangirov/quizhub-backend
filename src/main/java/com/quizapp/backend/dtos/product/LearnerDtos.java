package com.quizapp.backend.dtos.product;

import com.quizapp.backend.enums.AttemptStatus;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class LearnerDtos {
    private LearnerDtos() {
    }

    public record Profile(@NotBlank @Size(min = 2, max = 30) String alias,
                          @NotNull Boolean leaderboardOptIn, @NotNull Goal dailyGoalType,
                          @NotNull @Min(1) @Max(100) Integer dailyGoalValue) {}
    public enum Goal { QUIZZES, QUESTIONS }
    public enum Sort { newest, title, popular, rating }

    public record CatalogQuiz(UUID id, String code, String title, String category, String description,
                              QuizPolicy.Difficulty difficulty, String language, QuizPolicy.Mode mode,
                              int questionCount, Integer timeLimitSec, boolean rankedEnabled, Instant publishedAt,
                              List<String> tags, BigDecimal rating, long ratingCount, long completedAttempts) {}
    public record Rating(@Min(1) @Max(5) int rating) {}
    public record Start(@Size(max = 72) String accessPassword) {}
    public record Resume(UUID attemptId, String attemptToken, String code, boolean showLeaderboard) {}
    public record HistoryClassroom(UUID id, String title) {}
    public record HistoryAssignment(UUID id, UUID classroomId, String title) {}
    public record HistoryFilters(List<HistoryClassroom> classrooms, List<HistoryAssignment> assignments) {}
    public record PersonalRecord(UUID quizId, UUID attemptId, String title, int versionNumber, BigDecimal percent, Instant finishedAt) {}

    public record AttemptSummary(UUID id, UUID quizId, String title, String category, QuizPolicy.Mode mode,
                                 AttemptStatus status, BigDecimal percent, Instant finishedAt) {}
    public record Category(String category, long completed, BigDecimal average) {}
    public record Activity(LocalDate day, long completed) {}
    public record Progress(long completed, long uniqueQuizzes, long answered, long correct, BigDecimal accuracy,
                           BigDecimal average, long practice, long assessment, long seconds, int streak,
                           long goalProgress, long passed, long passEligible, List<Category> categories,
                           List<Activity> activity) {}
    public record Dashboard(Profile profile, Progress progress, List<AttemptSummary> recent,
                            List<AttemptSummary> active, List<CatalogQuiz> recommended) {}
    public record Achievement(String code, Instant earnedAt) {}
}
