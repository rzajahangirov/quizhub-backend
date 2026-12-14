package com.quizapp.backend.entity;

import com.quizapp.backend.enums.AttemptStatus;
import com.quizapp.backend.dtos.product.QuizPolicy;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "attempts", uniqueConstraints =
        @UniqueConstraint(name = "uq_attempts_version_id", columnNames = {"quiz_version_id", "id"}),
        indexes = {
                @Index(name = "idx_attempts_leaderboard", columnList = "quiz_version_id, status, score, finished_at"),
                @Index(name = "idx_attempts_status_expires", columnList = "status, expires_at"),
                @Index(name = "idx_attempts_status_started", columnList = "status, started_at")
        })
public class Attempt {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "quiz_version_id", nullable = false,
            foreignKey = @ForeignKey(name = "fk_attempts_version", options = "on delete restrict"))
    private QuizVersion quizVersion;

    @Column(name = "player_name", nullable = false, length = 100)
    private String playerName;

    @Column(name = "access_token_hash", nullable = false, unique = true, length = 64)
    private String accessTokenHash;

    @Column(name = "access_expires_at", nullable = false)
    private Instant accessExpiresAt;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @ColumnDefault("'IN_PROGRESS'")
    @Column(nullable = false, columnDefinition = "attempt_status")
    private AttemptStatus status = AttemptStatus.IN_PROGRESS;

    @Column(name = "student_id")
    private UUID studentId;

    private UUID assignmentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "play_mode", nullable = false, length = 10)
    private QuizPolicy.Mode playMode = QuizPolicy.Mode.ASSESSMENT;

    @Column(precision = 10, scale = 2)
    private BigDecimal earnedPoints;

    private Integer maxPoints;

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private GradingStatus gradingStatus;

    public enum GradingStatus { PENDING, FINALIZED }

    @Column(name = "rank_eligible", nullable = false)
    private boolean rankEligible;

    private Integer score;

    @Column(name = "total_questions", nullable = false)
    private int totalQuestions;

    @Column(name = "duration_sec")
    private Integer durationSec;

    @ColumnDefault("now()")
    @Column(name = "started_at", nullable = false, updatable = false)
    private Instant startedAt;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "finished_at")
    private Instant finishedAt;
}
