package com.quizapp.backend.entity;

import com.quizapp.backend.enums.VersionStatus;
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
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "quiz_versions", uniqueConstraints =
        @UniqueConstraint(name = "uq_quiz_versions_number", columnNames = {"quiz_id", "version_number"}),
        indexes = {
                @Index(name = "idx_quiz_versions_status", columnList = "quiz_id, status"),
                // Hibernate treats parenthesized expressions as indexes instead of unique constraints.
                @Index(name = "uq_quiz_versions_one_draft", columnList = "(quiz_id)",
                        unique = true, options = "where status = 'DRAFT'"),
                @Index(name = "uq_quiz_versions_one_published", columnList = "(quiz_id)",
                        unique = true, options = "where status = 'PUBLISHED'")
        })
public class QuizVersion extends TimestampedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "quiz_id", nullable = false,
            foreignKey = @ForeignKey(name = "fk_quiz_versions_quiz", options = "on delete restrict"))
    private Quiz quiz;

    @Column(name = "version_number", nullable = false)
    private int versionNumber;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @ColumnDefault("'DRAFT'")
    @Column(nullable = false, columnDefinition = "version_status")
    private VersionStatus status = VersionStatus.DRAFT;

    @Column(nullable = false, length = 100)
    private String title;

    @Column(columnDefinition = "text")
    private String description;

    @Column(nullable = false, length = 100)
    private String category;

    @Column(name = "time_limit_sec")
    private Integer timeLimitSec;

    @ColumnDefault("false")
    @Column(name = "shuffle_questions", nullable = false)
    private boolean shuffleQuestions;

    @ColumnDefault("false")
    @Column(name = "shuffle_options", nullable = false)
    private boolean shuffleOptions;

    @ColumnDefault("false")
    @Column(name = "show_leaderboard", nullable = false)
    private boolean showLeaderboard;

    @ColumnDefault("true")
    @Column(name = "show_answer_review", nullable = false)
    private boolean showAnswerReview = true;

    @Setter(AccessLevel.NONE)
    @Version
    @ColumnDefault("0")
    @Column(nullable = false)
    private int revision;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "product_settings", columnDefinition = "jsonb")
    private QuizPolicy productSettings;

    @Column(name = "access_password_hash")
    private String accessPasswordHash;

    @Column(name = "published_at")
    private Instant publishedAt;
}
