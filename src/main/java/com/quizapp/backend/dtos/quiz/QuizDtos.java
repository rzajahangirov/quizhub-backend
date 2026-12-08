package com.quizapp.backend.dtos.quiz;

import com.fasterxml.jackson.annotation.JsonSetter;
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
                                @NotNull List<@NotNull @Valid OptionInput> options,
                                @NotNull @Min(0) Integer revision) {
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
                          int revision, Instant publishedAt, List<QuestionView> questions) {
    }

    public record Detail(UUID id, String code, QuizStatus status, Instant archivedAt, Version draft,
                         VersionSummary published) {
    }

    public record QuestionView(UUID id, String text, String explanation, int position, List<OptionView> options) {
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
