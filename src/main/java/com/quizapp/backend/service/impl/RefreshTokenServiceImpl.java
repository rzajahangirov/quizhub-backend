package com.quizapp.backend.service.impl;

import com.quizapp.backend.entity.RefreshToken;
import com.quizapp.backend.entity.Teacher;
import com.quizapp.backend.exception.InvalidCredentialsException;
import com.quizapp.backend.repository.RefreshTokenRepository;
import com.quizapp.backend.repository.TeacherRepository;
import com.quizapp.backend.security.OpaqueTokens;
import com.quizapp.backend.service.RefreshTokenService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class RefreshTokenServiceImpl implements RefreshTokenService {
    private static final Duration LIFETIME = Duration.ofDays(7);

    private final RefreshTokenRepository tokens;
    private final TeacherRepository teachers;
    private final OpaqueTokens opaqueTokens;
    private final Clock clock;

    @Override
    @Transactional
    public Issued issue(Teacher teacher) {
        Instant now = timestamp();
        var current = teachers.lockById(teacher.getId()).filter(account -> !account.isSuspended()).orElseThrow(RefreshTokenServiceImpl::invalidSession);
        return create(current, UUID.randomUUID(), now, now.plus(LIFETIME));
    }

    @Override
    @Transactional(noRollbackFor = InvalidCredentialsException.class)
    public Issued rotate(String token) {
        RefreshToken previous = lockedToken(token).orElseThrow(RefreshTokenServiceImpl::invalidSession);
        Instant now = timestamp();
        if (previous.getRevokedAt() != null) {
            tokens.revokeFamily(previous.getFamilyId(), now);
            throw invalidSession();
        }
        if (previous.getUser().isSuspended() || !now.isBefore(previous.getExpiresAt())) {
            throw invalidSession();
        }

        previous.setRevokedAt(now);
        return create(previous.getUser(), previous.getFamilyId(), now, previous.getExpiresAt());
    }

    @Override
    @Transactional
    public void revoke(String token) {
        lockedToken(token).ifPresent(record -> tokens.revokeFamily(record.getFamilyId(), timestamp()));
    }

    @Override
    @Transactional
    public void removeExpired() {
        tokens.deleteExpiredBatch(timestamp());
    }

    private Optional<RefreshToken> lockedToken(String raw) {
        if (!opaqueTokens.hasValidFormat(raw)) {
            return Optional.empty();
        }
        String hash = opaqueTokens.hash(raw);
        return tokens.findOwnerIdByHash(hash)
                .flatMap(teachers::lockById)
                .flatMap(teacher -> tokens.findByTokenHash(hash));
    }

    private Issued create(Teacher teacher, UUID family, Instant createdAt, Instant expiresAt) {
        String raw = opaqueTokens.generate();
        var record = new RefreshToken();
        record.setUser(teacher);
        record.setFamilyId(family);
        record.setTokenHash(opaqueTokens.hash(raw));
        record.setCreatedAt(createdAt);
        record.setExpiresAt(expiresAt);
        tokens.save(record);
        return new Issued(teacher, raw, expiresAt);
    }

    private Instant timestamp() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static InvalidCredentialsException invalidSession() {
        return new InvalidCredentialsException("Invalid refresh session");
    }
}
