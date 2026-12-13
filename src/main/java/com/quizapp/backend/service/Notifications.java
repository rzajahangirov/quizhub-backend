package com.quizapp.backend.service;

import com.quizapp.backend.exception.ResourceNotFoundException;
import com.quizapp.backend.payloads.PaginationPayload;
import com.quizapp.backend.repository.CatalogReader;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Types;
import java.time.Instant;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class Notifications {
    private final JdbcClient jdbc;

    public enum Type {
        ASSIGNMENT_PUBLISHED("A classroom assignment is available."),
        ASSIGNMENT_DUE_SOON("A classroom assignment is due soon."),
        GRADE_FINALIZED("An attempt grade is available."),
        ACHIEVEMENT_EARNED("You earned a new achievement."),
        CLASSROOM_APPROVED("Your classroom membership is approved."),
        QUIZ_MODERATION_NOTICE("The public visibility of one of your quizzes changed."),
        LIVE_INVITE("You are invited to a live quiz.");

        private final String message;

        Type(String message) {
            this.message = message;
        }
    }

    public record Entry(UUID id, Type type, UUID resourceId, String message, Instant createdAt, Instant readAt, String joinCode) {}
    public record Inbox(PaginationPayload<Entry> page, long unread) {}

    public Inbox list(UUID recipient, int page, int size) {
        var sql = " from notifications n where n.recipient_id = :user";
        long total = jdbc.sql("select count(*)" + sql).param("user", recipient).query(Long.class).single();
        long unread = jdbc.sql("select count(*)" + sql + " and read_at is null").param("user", recipient).query(Long.class).single();
        var rows = jdbc.sql("""
                select n.*, (select l.pin from live_sessions l where l.id = n.resource_id and l.state = 'LOBBY'
                         and l.updated_at > now() - interval '2 hours' and n.type = 'LIVE_INVITE') join_code
                """ + sql + " order by created_at desc, id limit :size offset :offset")
                .param("user", recipient).param("size", size).param("offset", (long) page * size)
                .query((rs, index) -> {
                    var read = rs.getTimestamp("read_at");
                    var type = Type.valueOf(rs.getString("type"));
                    return new Entry(rs.getObject("id", UUID.class), type, rs.getObject("resource_id", UUID.class), type.message,
                            rs.getTimestamp("created_at").toInstant(), read == null ? null : read.toInstant(), rs.getString("join_code"));
                }).list();
        return new Inbox(CatalogReader.pagination(rows, page, size, total), unread);
    }

    @Transactional
    public void read(UUID recipient, UUID id) {
        int changed = jdbc.sql("update notifications set read_at = coalesce(read_at, now()) where recipient_id = :user and id = :id")
                .param("user", recipient).param("id", id).update();
        if (changed == 0) {
            throw new ResourceNotFoundException("Notification not found");
        }
    }

    @Transactional
    public void readAll(UUID recipient) {
        jdbc.sql("update notifications set read_at = now() where recipient_id = :user and read_at is null").param("user", recipient).update();
    }

    public void add(UUID recipient, Type type, UUID resource, String key) {
        jdbc.sql("""
                insert into notifications (recipient_id, type, resource_id, dedupe_key)
                values (:user, :type, :resource, :key) on conflict (recipient_id, dedupe_key) do nothing
                """).param("user", recipient).param("type", type.name()).param("resource", resource, Types.OTHER)
                .param("key", type.name() + ":" + key).update();
    }

    public int inviteLive(UUID session, UUID classroom) {
        return jdbc.sql("""
                insert into notifications (recipient_id, type, resource_id, dedupe_key)
                select m.student_id, 'LIVE_INVITE', :session, 'LIVE_INVITE:' || cast(:session as text)
                from classroom_members m join classrooms c on c.id = m.classroom_id join users u on u.id = m.student_id
                where m.classroom_id = :classroom and c.status = 'ACTIVE' and m.status = 'ACTIVE' and not u.suspended
                on conflict (recipient_id, dedupe_key) do nothing
                """).param("session", session).param("classroom", classroom).update();
    }

    public void assignment(UUID id) {
        jdbc.sql("""
                insert into notifications (recipient_id, type, resource_id, dedupe_key)
                select student_id, 'ASSIGNMENT_PUBLISHED', :id, 'ASSIGNMENT_PUBLISHED:' || cast(:id as text)
                from assignment_recipients where assignment_id = :id and not excused
                on conflict (recipient_id, dedupe_key) do nothing
                """).param("id", id).update();
    }

    @Scheduled(fixedDelay = 300_000, initialDelay = 60_000)
    public void dueSoon() {
        jdbc.sql("""
                insert into notifications (recipient_id, type, resource_id, dedupe_key)
                select r.student_id, 'ASSIGNMENT_DUE_SOON', a.id, 'ASSIGNMENT_DUE_SOON:' || cast(a.id as text)
                from assignments a join assignment_recipients r on r.assignment_id = a.id
                join classroom_members m on m.classroom_id = a.classroom_id and m.student_id = r.student_id
                where a.status = 'PUBLISHED' and m.status = 'ACTIVE' and not r.excused
                    and a.due_at > now() and a.due_at <= now() + interval '24 hours'
                    and not exists(select from attempts x where x.assignment_id = a.id and x.student_id = r.student_id
                                   and x.status in ('SUBMITTED','TIMED_OUT'))
                on conflict (recipient_id, dedupe_key) do nothing
                """).update();
    }
}
