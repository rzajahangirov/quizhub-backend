package com.quizapp.backend.service;

import com.quizapp.backend.dtos.product.QuizPolicy;
import com.quizapp.backend.enums.AttemptStatus;
import com.quizapp.backend.exception.ConflictException;
import com.quizapp.backend.exception.ResourceNotFoundException;
import com.quizapp.backend.repository.AttemptRepository;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class IntegrityEvents {
    private final JdbcClient jdbc;
    private final AttemptRepository attempts;
    private final QuizDraftAccess access;
    private final Clock clock;

    public enum Type { VISIBILITY_HIDDEN, FULLSCREEN_EXIT, RECONNECT }
    public record Input(@NotNull Type type) {}
    public record Event(Type type, Instant occurredAt) {}

    @Transactional
    public void record(UUID identity, UUID id, Input input) {
        if (!id.equals(identity)) {
            throw missing();
        }
        var attempt = attempts.lockById(id).orElseThrow(IntegrityEvents::missing);
        var now = clock.instant();
        if (attempt.getStatus() != AttemptStatus.IN_PROGRESS || !now.isBefore(attempt.getAccessExpiresAt())
                || attempt.getExpiresAt() != null && !now.isBefore(attempt.getExpiresAt())
                || !QuizPolicy.of(attempt.getQuizVersion()).integrityEnabled()) {
            throw new ConflictException("The attempt does not accept integrity events");
        }
        jdbc.sql("""
                insert into attempt_events (id, attempt_id, event_type, occurred_at)
                select :event, :id, :type, :now
                where (select count(*) from attempt_events where attempt_id = :id) < 100
                    and not exists (select from attempt_events where attempt_id = :id and event_type = :type and occurred_at > :recent)
                """).param("event", UUID.randomUUID()).param("id", id).param("type", input.type().name())
                .param("now", now.atOffset(ZoneOffset.UTC)).param("recent", now.minusSeconds(2).atOffset(ZoneOffset.UTC)).update();
    }

    @Transactional(readOnly = true)
    public List<Event> timeline(UUID teacher, UUID quiz, UUID attempt) {
        access.owned(teacher, quiz);
        boolean valid = jdbc.sql("""
                select exists(select from attempts a join quiz_versions v on v.id = a.quiz_version_id where a.id = :id and v.quiz_id = :quiz)
                """).param("id", attempt).param("quiz", quiz).query(Boolean.class).single();
        if (!valid) {
            throw missing();
        }
        return jdbc.sql("select event_type, occurred_at from attempt_events where attempt_id = :id order by occurred_at, id limit 100")
                .param("id", attempt).query((rs, i) -> new Event(Type.valueOf(rs.getString(1)), rs.getTimestamp(2).toInstant())).list();
    }

    @Scheduled(fixedDelay = 3_600_000, initialDelay = 3_600_000)
    public void trim() {
        jdbc.sql("delete from attempt_events where occurred_at < now() - interval '30 days'").update();
    }

    private static ResourceNotFoundException missing() {
        return new ResourceNotFoundException("Attempt not found");
    }
}
