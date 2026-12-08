package com.quizapp.backend.repository;

import com.quizapp.backend.entity.Attempt;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface AttemptRepository extends JpaRepository<Attempt, UUID> {
    @Query("select a.id from Attempt a where a.accessTokenHash = :hash and a.accessExpiresAt > :now")
    Optional<UUID> findActiveIdentity(String hash, Instant now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Attempt a where a.id = :id")
    Optional<Attempt> lockById(UUID id);
}
