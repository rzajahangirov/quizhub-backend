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
        return create(teacher, UUID.randomUUID(), clock.instant().plus(LIFETIME));
    }

    @Override
    @Transactional(noRollbackFor = InvalidCredentialsException.class)
    public Issued rotate(String token) {
        RefreshToken previous = lockedToken(token).orElseThrow(RefreshTokenServiceImpl::invalidSession);
        Instant now = clock.instant();
        if (previous.getRevokedAt() != null) {
            tokens.revokeFamily(previous.getFamilyId(), now);
            throw invalidSession();
        }
        if (!now.isBefore(previous.getExpiresAt())) {
            throw invalidSession();
        }

        previous.setRevokedAt(now);
        return create(previous.getUser(), previous.getFamilyId(), previous.getExpiresAt());
    }

    @Override
    @Transactional
    public void revoke(String token) {
        lockedToken(token).ifPresent(record -> tokens.revokeFamily(record.getFamilyId(), clock.instant()));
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

    private Issued create(Teacher teacher, UUID family, Instant expiresAt) {
        String raw = opaqueTokens.generate();
        var record = new RefreshToken();
        record.setUser(teacher);
        record.setFamilyId(family);
        record.setTokenHash(opaqueTokens.hash(raw));
        record.setExpiresAt(expiresAt);
        tokens.save(record);
        return new Issued(teacher, raw, expiresAt);
    }

    private static InvalidCredentialsException invalidSession() {
        return new InvalidCredentialsException("Invalid refresh session");
    }
}
