package com.quizapp.backend.repository;

import com.quizapp.backend.entity.Question;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface QuestionRepository extends JpaRepository<Question, UUID> {
    List<Question> findByQuizVersionIdOrderByPositionAsc(UUID versionId);
    Optional<Question> findByIdAndQuizVersionId(UUID id, UUID versionId);
    long countByQuizVersionId(UUID versionId);
}
