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

    public enum Type { VISIBILITY_HIDDEN, FULLSCREEN_EXIT, RECONNECT, DUPLICATE_CONNECTION, UNUSUAL_ANSWER_TIMING }
    public enum ClientType { VISIBILITY_HIDDEN, FULLSCREEN_EXIT, RECONNECT }
    public record Input(@NotNull ClientType type) {}
    public record Presence(@NotNull UUID connectionId) {}
    public record Event(Type type, Instant occurredAt) {}

    @Transactional
    public void record(UUID identity, UUID id, Input input) {
        var now = clock.instant();
        requireOpen(identity, id, now);
        append(id, Type.valueOf(input.type().name()), now, 2);
    }

    @Transactional
    public void heartbeat(UUID identity, UUID id, Presence input) {
        var now = clock.instant();
        requireOpen(identity, id, now);
        var stamp = now.atOffset(ZoneOffset.UTC);
        var recent = now.minusSeconds(50).atOffset(ZoneOffset.UTC);
        jdbc.sql("delete from attempt_presence where attempt_id = :id and last_seen < :recent")
                .param("id", id).param("recent", recent).update();
        var previous = jdbc.sql("select last_seen from attempt_presence where attempt_id = :id and connection_id = :connection")
                .param("id", id).param("connection", input.connectionId()).query(java.time.OffsetDateTime.class).optional();
        if (previous.isPresent() && previous.get().isAfter(stamp.minusSeconds(5))) return;
        if (previous.isPresent()) {
            boolean overlapping = jdbc.sql("""
                    select exists (select from attempt_presence where attempt_id = :id and connection_id <> :connection
                          and last_seen > :previous)
                    """).param("id", id).param("connection", input.connectionId()).param("previous", previous.get())
                    .query(Boolean.class).single();
            if (overlapping) append(id, Type.DUPLICATE_CONNECTION, now, 60);
        }
        jdbc.sql("""
                insert into attempt_presence (attempt_id, connection_id, last_seen)
                select :id, :connection, :stamp
                where :known or (select count(*) from attempt_presence where attempt_id = :id) < 4
                on conflict (attempt_id, connection_id) do update set last_seen = excluded.last_seen
                """).param("id", id).param("connection", input.connectionId()).param("stamp", stamp)
                .param("known", previous.isPresent()).update();
    }

    public void observeTiming(UUID id, Instant now) {
        boolean unusual = jdbc.sql("""
                select count(*) = 6 and count(*) filter(where previous is not null and sampled - previous < interval '400 milliseconds') = 5
                from (
                    select sampled, lag(sampled) over (order by sampled) previous
                    from (select first_answered_at sampled from attempt_answers
                          where attempt_id = :id and first_answered_at is not null order by first_answered_at desc limit 6) newest
                ) measured
                """).param("id", id).query(Boolean.class).single();
        if (unusual) append(id, Type.UNUSUAL_ANSWER_TIMING, now, 86_400);
    }

    private void requireOpen(UUID identity, UUID id, Instant now) {
        if (!id.equals(identity)) {
            throw missing();
        }
        var attempt = attempts.lockById(id).orElseThrow(IntegrityEvents::missing);
        if (attempt.getStatus() != AttemptStatus.IN_PROGRESS || !now.isBefore(attempt.getAccessExpiresAt())
                || attempt.getExpiresAt() != null && !now.isBefore(attempt.getExpiresAt())
                || !QuizPolicy.of(attempt.getQuizVersion()).integrityEnabled()) {
            throw new ConflictException("The attempt does not accept integrity events");
        }
    }

    private void append(UUID id, Type type, Instant now, long cooldownSeconds) {
        jdbc.sql("""
                insert into attempt_events (id, attempt_id, event_type, occurred_at)
                select :event, :id, :type, :now
                where (select count(*) from attempt_events where attempt_id = :id) < 100
                    and not exists (select from attempt_events where attempt_id = :id and event_type = :type and occurred_at > :recent)
                """).param("event", UUID.randomUUID()).param("id", id).param("type", type.name())
                .param("now", now.atOffset(ZoneOffset.UTC)).param("recent", now.minusSeconds(cooldownSeconds).atOffset(ZoneOffset.UTC)).update();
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
        jdbc.sql("delete from attempt_presence where last_seen < now() - interval '60 seconds'").update();
    }

    private static ResourceNotFoundException missing() {
        return new ResourceNotFoundException("Attempt not found");
    }
}
