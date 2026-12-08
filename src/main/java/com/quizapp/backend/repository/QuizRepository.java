package com.quizapp.backend.repository;

import com.quizapp.backend.entity.Quiz;
import com.quizapp.backend.enums.QuizStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

public interface QuizRepository extends JpaRepository<Quiz, UUID> {
    Optional<Quiz> findByIdAndOwnerId(UUID id, UUID ownerId);
    Optional<Quiz> findByCodeAndStatus(String code, QuizStatus status);
    boolean existsByCode(String code);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select q from Quiz q where q.id = :id and q.owner.id = :ownerId")
    Optional<Quiz> lockOwned(UUID id, UUID ownerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select q from Quiz q where q.code = :code and q.status = :status")
    Optional<Quiz> lockByCodeAndStatus(String code, QuizStatus status);

    @Query("""
            select q from Quiz q where q.owner.id = :ownerId
            and (:allStatuses = true or q.status = :status)
            and (:pattern = '' or exists (
                select v.id from QuizVersion v where v.quiz = q
                and v.versionNumber = (select max(recent.versionNumber) from QuizVersion recent where recent.quiz = q)
                and (lower(v.title) like :pattern escape '!' or lower(v.category) like :pattern escape '!')
            ))
            """)
    Page<Quiz> findOwned(UUID ownerId, boolean allStatuses, QuizStatus status, String pattern, Pageable pageable);
}
