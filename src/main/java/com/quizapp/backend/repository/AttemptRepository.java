package com.quizapp.backend.repository;

import com.quizapp.backend.entity.Attempt;
import com.quizapp.backend.enums.AttemptStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AttemptRepository extends JpaRepository<Attempt, UUID> {
    @Query("select a from Attempt a where a.quizVersion.id = :versionId and a.status in :statuses and a.assignmentId is null and (a.gradingStatus is null or a.gradingStatus <> com.quizapp.backend.entity.Attempt.GradingStatus.PENDING)")
    Page<Attempt> findByQuizVersionIdAndStatusIn(UUID versionId, Collection<AttemptStatus> statuses, Pageable pageable);
    @Query("select a from Attempt a where a.quizVersion.id = :versionId and a.status in :statuses and a.assignmentId is null and (a.gradingStatus is null or a.gradingStatus <> com.quizapp.backend.entity.Attempt.GradingStatus.PENDING)")
    List<Attempt> findByQuizVersionIdAndStatusIn(UUID versionId, Collection<AttemptStatus> statuses, Sort sort);

    @Query(value = """
            select * from attempts where quiz_version_id = :version and assignment_id is null
                and status in ('SUBMITTED','TIMED_OUT') and grading_status is distinct from 'PENDING'
            order by 100.0 * coalesce(earned_points, score) / coalesce(max_points, total_questions) desc,
                finished_at, id limit 10
            """, nativeQuery = true)
    List<Attempt> quizLeaderboard(UUID version);

    long countByStudentIdAndQuizVersionQuizIdAndPlayModeAndAssignmentIdIsNull(UUID studentId, UUID quizId, com.quizapp.backend.dtos.product.QuizPolicy.Mode mode);

    @Query("""
            select a.id from Attempt a where a.accessTokenHash = :hash and a.accessExpiresAt > :now
            and (a.studentId is null or exists(select u.id from Teacher u where u.id = a.studentId and u.suspended = false))
            """)
    Optional<UUID> findActiveIdentity(String hash, Instant now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Attempt a where a.id = :id")
    Optional<Attempt> lockById(UUID id);

    @Query(value = """
            select * from attempts
            where status = 'IN_PROGRESS'
              and (expires_at <= :now or (expires_at is null and started_at <= :abandonedBefore))
            order by coalesce(expires_at, started_at + interval '24 hours'), id
            limit :size
            for update skip locked
            """, nativeQuery = true)
    List<Attempt> lockDue(Instant now, Instant abandonedBefore, int size);
}
