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
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.ColumnDefault;

import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "options", uniqueConstraints = {
        @UniqueConstraint(name = "uq_options_question_position", columnNames = {"question_id", "position"}),
        @UniqueConstraint(name = "uq_options_question_id", columnNames = {"question_id", "id"})
}, indexes = @Index(name = "uq_options_one_correct", columnList = "(question_id)",
        unique = true, options = "where is_correct"))
public class Option {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "question_id", nullable = false,
            foreignKey = @ForeignKey(name = "fk_options_question", options = "on delete restrict"))
    private Question question;

    @Column(nullable = false, columnDefinition = "text")
    private String text;

    @Column(nullable = false)
    private int position;

    @ColumnDefault("false")
    @Column(name = "is_correct", nullable = false)
    private boolean correct;
}
