package com.quizapp.backend.entity;

import com.quizapp.backend.dtos.product.TypedQuestion;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "questions", uniqueConstraints = {
        @UniqueConstraint(name = "uq_questions_version_position", columnNames = {"quiz_version_id", "position"}),
        @UniqueConstraint(name = "uq_questions_version_id", columnNames = {"quiz_version_id", "id"})
})
public class Question {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "quiz_version_id", nullable = false,
            foreignKey = @ForeignKey(name = "fk_questions_version", options = "on delete restrict"))
    private QuizVersion quizVersion;

    @Column(nullable = false, columnDefinition = "text")
    private String text;

    @Column(columnDefinition = "text")
    private String explanation;

    @Column(nullable = false)
    private int position;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "product_question", columnDefinition = "jsonb")
    @Setter(lombok.AccessLevel.NONE)
    private TypedQuestion typed;

    @Setter(lombok.AccessLevel.NONE)
    private UUID answerScope;

    @Setter(lombok.AccessLevel.NONE)
    private UUID mediaId;

    public void setTyped(TypedQuestion value) {
        typed = value;
        mediaId = value == null ? null : value.mediaId();
        answerScope = value == null ? null : answerScope == null ? UUID.randomUUID() : answerScope;
    }
}
