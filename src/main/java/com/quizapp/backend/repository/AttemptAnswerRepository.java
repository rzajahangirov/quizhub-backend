package com.quizapp.backend.repository;

import com.quizapp.backend.entity.AttemptAnswer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AttemptAnswerRepository extends JpaRepository<AttemptAnswer, UUID> {
    List<AttemptAnswer> findByAttemptIdOrderByQuestionPositionAsc(UUID attemptId);
    Optional<AttemptAnswer> findByAttemptIdAndQuestionId(UUID attemptId, UUID questionId);
    @org.springframework.data.jpa.repository.Query("select count(a) from AttemptAnswer a where a.attemptId = :attemptId and a.answeredAt is not null")
    int countAnswered(UUID attemptId);
}
