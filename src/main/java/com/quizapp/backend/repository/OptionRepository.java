package com.quizapp.backend.repository;

import com.quizapp.backend.entity.Option;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface OptionRepository extends JpaRepository<Option, UUID> {
    List<Option> findByQuestionQuizVersionIdOrderByPositionAsc(UUID versionId);

    @Modifying(flushAutomatically = true)
    @Query("delete from Option o where o.question.id = :questionId")
    int deleteForQuestion(UUID questionId);

    @Modifying(flushAutomatically = true)
    @Query("delete from Option o where o.question.quizVersion.id = :versionId")
    int deleteForVersion(UUID versionId);
}
