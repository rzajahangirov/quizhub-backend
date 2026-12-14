package com.quizapp.backend.dtos.quiz;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.quizapp.backend.dtos.product.TypedQuestion;
import com.quizapp.backend.dtos.product.QuizPolicy;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.DecimalMax;
import java.math.BigDecimal;
import com.quizapp.backend.enums.QuizStatus;
import com.quizapp.backend.enums.VersionStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class QuizDtos {
    private QuizDtos() {
    }

    public record CreateQuiz(@NotBlank @Size(max = 100) String title,
                             @Size(max = 2000) String description,
                             @NotBlank @Size(max = 100) String category) {
        public CreateQuiz {
            title = trimmed(title);
            description = trimmed(description);
            category = trimmed(category);
        }
    }

    @Getter
    @Setter
    public static class PatchDraft {
        @NotNull @Min(0) private Integer revision;
        @Size(max = 100) private String title;
        @Size(max = 100) private String category;
        @Size(max = 2000) private String description;
        private Integer timeLimitSec;
        private Boolean shuffleQuestions;
        private Boolean shuffleOptions;
        private Boolean showLeaderboard;
        private Boolean showAnswerReview;
        private QuizPolicy.Visibility visibility;
        private QuizPolicy.Mode mode;
        private QuizPolicy.Difficulty difficulty;
        @Pattern(regexp = "AZ|EN") private String language;
        private QuizPolicy.Review reviewPolicy;
        private QuizPolicy.Close closePolicy;
        private Boolean rankedEnabled;
        private Boolean integrityEnabled;
        private Boolean ratingsEnabled;
        private Boolean practiceFeedback;
        @Size(max = 10) private List<@NotBlank @Size(max = 30) String> tags;
        private Instant availableFrom;
        @Setter(lombok.AccessLevel.NONE) private boolean availableFromPresent;
        @JsonSetter("availableFrom")
        public void setAvailableFrom(Instant value) {
            availableFromPresent = true;
            availableFrom = value;
        }

        private Instant availableUntil;
        @Setter(lombok.AccessLevel.NONE) private boolean availableUntilPresent;
        @JsonSetter("availableUntil")
        public void setAvailableUntil(Instant value) {
            availableUntilPresent = true;
            availableUntil = value;
        }

        @DecimalMin("0") @DecimalMax("100") private BigDecimal passingPercent;
        @Setter(lombok.AccessLevel.NONE) private boolean passingPercentPresent;
        @JsonSetter("passingPercent")
        public void setPassingPercent(BigDecimal value) {
            passingPercentPresent = true;
            passingPercent = value;
        }

        @Min(1) @Max(100) private Integer attemptLimit;
        @Setter(lombok.AccessLevel.NONE) private boolean attemptLimitPresent;
        @JsonSetter("attemptLimit")
        public void setAttemptLimit(Integer value) {
            attemptLimitPresent = true;
            attemptLimit = value;
        }

        @Min(1) @Max(100) private Integer poolSize;
        @Setter(lombok.AccessLevel.NONE) private boolean poolSizePresent;
        @JsonSetter("poolSize")
        public void setPoolSize(Integer value) {
            poolSizePresent = true;
            poolSize = value;
        }

        @Size(max = 72) private String accessPassword;
        @Setter(lombok.AccessLevel.NONE) private boolean accessPasswordPresent;
        @JsonSetter("accessPassword")
        public void setAccessPassword(String value) {
            accessPasswordPresent = true;
            accessPassword = value;
        }

        public boolean hasProductSettings() {
            return visibility != null || mode != null || difficulty != null || language != null || reviewPolicy != null
                    || closePolicy != null || rankedEnabled != null || integrityEnabled != null || ratingsEnabled != null || practiceFeedback != null
                    || tags != null || availableFromPresent || availableUntilPresent || passingPercentPresent || attemptLimitPresent || poolSizePresent || accessPasswordPresent;
        }

        @Setter(lombok.AccessLevel.NONE) private boolean descriptionPresent;
        @Setter(lombok.AccessLevel.NONE) private boolean timeLimitPresent;

        @JsonSetter("description")
        public void setDescription(String description) {
            this.description = description;
            descriptionPresent = true;
        }

        @JsonSetter("timeLimitSec")
        public void setTimeLimitSec(Integer timeLimitSec) {
            this.timeLimitSec = timeLimitSec;
            timeLimitPresent = true;
        }
    }

    public record OptionInput(@Size(max = 500) String text, @NotNull Boolean correct) {
    }

    public record QuestionInput(@Size(max = 2000) String text, @Size(max = 2000) String explanation,
                                List<@NotNull @Valid OptionInput> options,
                                @NotNull @Min(0) Integer revision, TypedQuestion.Type type, Integer points,
                                QuizPolicy.Difficulty difficulty, List<String> acceptedAnswers, Boolean caseSensitive,
                                BigDecimal target, BigDecimal tolerance, String unit, List<TypedQuestion.Pair> pairs,
                                String rubric, String exemplar, UUID mediaId) {
        public QuestionInput(String text, String explanation, List<OptionInput> options, Integer revision) {
            this(text, explanation, options, revision, null, null, null, null, null, null, null, null, null, null, null, null);
        }

        public TypedQuestion typed() {
            return type == null ? null : new TypedQuestion(type, text, points, difficulty, explanation, options, acceptedAnswers,
                    caseSensitive, target, tolerance, unit, pairs, rubric, exemplar, mediaId);
        }

        public static QuestionInput from(TypedQuestion question, int revision) {
            return new QuestionInput(question.text(), question.explanation(), question.options(), revision, question.type(),
                    question.points(), question.difficulty(), question.acceptedAnswers(), question.caseSensitive(), question.target(),
                    question.tolerance(), question.unit(), question.pairs(), question.rubric(), question.exemplar(), question.mediaId());
        }
    }

    public record OrderQuestions(@NotNull @Size(max = 100) List<@NotNull UUID> questionIds,
                                 @NotNull @Min(0) Integer revision) {
    }

    public record Revision(@NotNull @Min(0) Integer revision) {
    }

    public record CopyQuiz(UUID versionId) {
    }

    public record Summary(UUID id, String code, QuizStatus status, String title, String category,
                          Instant updatedAt, Integer versionNumber) {
    }

    public record VersionSummary(UUID id, int versionNumber, VersionStatus status, String title,
                                 int revision, Instant publishedAt) {
    }

    public record Version(UUID id, int versionNumber, VersionStatus status, String title,
                          String description, String category, Integer timeLimitSec, boolean shuffleQuestions,
                          boolean shuffleOptions, boolean showLeaderboard, boolean showAnswerReview,
                          int revision, Instant publishedAt, List<QuestionView> questions, QuizPolicy settings) {
    }

    public record Detail(UUID id, String code, QuizStatus status, Instant archivedAt, Version draft,
                         VersionSummary published) {
    }

    public record QuestionView(UUID id, String text, String explanation, int position, List<OptionView> options, TypedQuestion typed, @com.fasterxml.jackson.annotation.JsonIgnore UUID answerScope) {
    }

    public record OptionView(UUID id, String text, int position, boolean correct) {
    }

    public record QuestionChange(int revision, QuestionView question) {
    }

    public record Published(String code, int versionNumber, UUID versionId, String joinPath) {
    }

    private static String trimmed(String value) {
        return value == null ? null : value.strip();
    }
}
