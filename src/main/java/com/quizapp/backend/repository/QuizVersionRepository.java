package com.quizapp.backend.repository;

import com.quizapp.backend.entity.QuizVersion;
import com.quizapp.backend.enums.QuizStatus;
import com.quizapp.backend.enums.VersionStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface QuizVersionRepository extends JpaRepository<QuizVersion, UUID> {
    Optional<QuizVersion> findByQuizIdAndStatus(UUID quizId, VersionStatus status);
    Optional<QuizVersion> findByIdAndQuizId(UUID id, UUID quizId);
    Optional<QuizVersion> findByQuizCodeAndQuizStatusAndStatus(String code, QuizStatus quizStatus, VersionStatus status);
    Optional<QuizVersion> findFirstByQuizIdOrderByVersionNumberDesc(UUID quizId);
    List<QuizVersion> findByQuizIdOrderByVersionNumberDesc(UUID quizId);

    @Query("""
            select v from QuizVersion v where v.quiz.id in :quizIds
                and v.versionNumber = (select max(recent.versionNumber) from QuizVersion recent where recent.quiz = v.quiz)
            """)
    List<QuizVersion> findLatest(Collection<UUID> quizIds);

    @Modifying(flushAutomatically = true)
    @Query("update QuizVersion v set v.revision = v.revision + 1, v.updatedAt = :now where v.id = :versionId and v.revision = :revision")
    int bumpRevision(UUID versionId, int revision, Instant now);
}
