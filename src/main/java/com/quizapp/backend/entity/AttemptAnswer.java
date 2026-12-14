package com.quizapp.backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinColumns;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.quizapp.backend.dtos.product.TypedQuestion;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "attempt_answers", uniqueConstraints = {
        @UniqueConstraint(name = "uq_attempt_answers_question", columnNames = {"attempt_id", "question_id"}),
        @UniqueConstraint(name = "uq_attempt_answers_position", columnNames = {"attempt_id", "question_position"})
}, indexes = @Index(name = "idx_attempt_answers_version_question", columnList = "quiz_version_id, question_id"))
public class AttemptAnswer {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    // The UUID fields own the columns shared by the three composite associations.
    @Column(name = "attempt_id", nullable = false)
    private UUID attemptId;

    @Column(name = "quiz_version_id", nullable = false)
    private UUID quizVersionId;

    @Column(name = "question_id", nullable = false)
    private UUID questionId;

    @Column(name = "option_id")
    private UUID optionId;

    @Setter(AccessLevel.NONE)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumns(value = {
            @JoinColumn(name = "quiz_version_id", referencedColumnName = "quiz_version_id",
                    insertable = false, updatable = false),
            @JoinColumn(name = "attempt_id", referencedColumnName = "id",
                    insertable = false, updatable = false)
    }, foreignKey = @ForeignKey(name = "fk_attempt_answers_attempt", options = "on delete restrict"))
    private Attempt attempt;

    @Setter(AccessLevel.NONE)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumns(value = {
            @JoinColumn(name = "quiz_version_id", referencedColumnName = "quiz_version_id",
                    insertable = false, updatable = false),
            @JoinColumn(name = "question_id", referencedColumnName = "id",
                    insertable = false, updatable = false)
    }, foreignKey = @ForeignKey(name = "fk_attempt_answers_question", options = "on delete restrict"))
    private Question question;

    @Setter(AccessLevel.NONE)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumns(value = {
            @JoinColumn(name = "question_id", referencedColumnName = "question_id",
                    insertable = false, updatable = false),
            @JoinColumn(name = "option_id", referencedColumnName = "id",
                    insertable = false, updatable = false)
    }, foreignKey = @ForeignKey(name = "fk_attempt_answers_option", options = "on delete restrict"))
    private Option option;

    @Column(name = "question_position", nullable = false)
    private int questionPosition;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "option_order", nullable = false, columnDefinition = "jsonb")
    private List<UUID> optionOrder;

    @Column(name = "is_correct")
    private Boolean correct;

    @Column(name = "answered_at")
    private Instant answeredAt;

    @Column(name = "first_answered_at")
    private Instant firstAnsweredAt;

    @Column(name = "typed_question", nullable = false)
    private boolean typedQuestion;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "product_answer", columnDefinition = "jsonb")
    private TypedQuestion.Answer productAnswer;

    @Column(nullable = false)
    private boolean flagged;

    @Column(precision = 10, scale = 2)
    private BigDecimal earnedPoints;

    @Column(nullable = false)
    private int gradeRevision;

    @Column(columnDefinition = "text")
    private String gradeFeedback;

    public boolean answered() {
        return optionId != null || productAnswer != null;
    }
}
