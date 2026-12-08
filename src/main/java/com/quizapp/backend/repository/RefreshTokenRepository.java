package com.quizapp.backend.repository;

import com.quizapp.backend.entity.RefreshToken;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {
    @Query("select t.user.id from RefreshToken t where t.tokenHash = :hash")
    Optional<UUID> findOwnerIdByHash(String hash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<RefreshToken> findByTokenHash(String tokenHash);

    @Modifying
    @Query("update RefreshToken t set t.revokedAt = :now where t.familyId = :family and t.revokedAt is null")
    int revokeFamily(UUID family, Instant now);

    @Modifying
    @Query(value = """
            delete from refresh_tokens where id in (
                select id from refresh_tokens where expires_at <= :now
                order by expires_at, id limit 1000 for update skip locked
            )
            """, nativeQuery = true)
    int deleteExpiredBatch(Instant now);
}
