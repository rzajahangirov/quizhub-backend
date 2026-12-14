package com.quizapp.backend.service;

import com.quizapp.backend.exception.ConflictException;
import com.quizapp.backend.exception.ResourceNotFoundException;
import com.quizapp.backend.payloads.PaginationPayload;
import com.quizapp.backend.repository.CatalogReader;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional
public class ProductModeration {
    private final JdbcClient jdbc;
    private final CatalogReader catalog;
    private final Notifications notifications;

    public enum ReportReason { INAPPROPRIATE, MISLEADING, OTHER }
    public enum Visibility { VISIBLE, HIDDEN }
    public enum AccountStatus { ACTIVE, SUSPENDED }
    public record AccountAction(@NotNull AccountStatus status, @NotBlank @Size(max = 500) String reason) {}
    public enum Resolution { RESOLVED, DISMISSED }
    public enum Collection { QUIZZES, USERS, REPORTS }

    public record Report(@NotNull ReportReason reason) {}
    public record Moderate(@NotNull Visibility status, @NotBlank @Size(max = 500) String reason) {}
    public record Resolve(@NotNull Resolution status, @NotBlank @Size(max = 500) String reason) {}
    public record Entry(UUID id, String label, String status, String role) {}
    public record Overview(long students, long teachers, long administrators, long publicQuizzes, long publishedQuizzes,
                           long assessmentCompleted, long practiceCompleted, long activeLiveSessions, long openReports) {}

    public void report(UUID learner, UUID quiz, Report input) {
        catalog.visible(quiz).orElseThrow(() -> new ResourceNotFoundException("Public quiz not found"));
        jdbc.sql("""
                insert into quiz_reports (quiz_id, reporter_id, reason) values (:quiz, :user, :reason)
                on conflict (quiz_id, reporter_id) where status = 'OPEN' do nothing
                """).param("quiz", quiz).param("user", learner).param("reason", input.reason().name()).update();
    }

    @Transactional(readOnly = true)
    public Overview overview() {
        return jdbc.sql("""
                select (select count(*) from users where role = 'STUDENT'),
                       (select count(*) from users where role = 'TEACHER'),
                       (select count(*) from users where role = 'SUPER_ADMIN'),
                       (select count(*) from quizzes q join quiz_versions v on v.quiz_id = q.id
                         where q.status = 'PUBLISHED' and v.status = 'PUBLISHED' and not q.public_hidden
                               and v.product_settings->>'visibility' = 'PUBLIC'),
                       (select count(*) from quizzes where status = 'PUBLISHED'),
                       (select count(*) from attempts where status in ('SUBMITTED','TIMED_OUT')
                               and grading_status is distinct from 'PENDING' and play_mode = 'ASSESSMENT'),
                       (select count(*) from attempts where status in ('SUBMITTED','TIMED_OUT')
                               and grading_status is distinct from 'PENDING' and play_mode = 'PRACTICE'),
                       (select count(*) from live_sessions where state not in ('FINISHED','CANCELLED') and updated_at > now() - interval '2 hours'),
                       (select count(*) from quiz_reports where status = 'OPEN')
                """).query((rs, row) -> new Overview(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4),
                rs.getLong(5), rs.getLong(6), rs.getLong(7), rs.getLong(8), rs.getLong(9))).single();
    }

    @Transactional(readOnly = true)
    public PaginationPayload<Entry> list(Collection kind, String search, int page, int size) {
        String source = switch (kind) {
            case QUIZZES -> """
                    select q.id, v.title as label, case when q.public_hidden then 'HIDDEN' else 'VISIBLE' end status, null as role
                    from quizzes q join quiz_versions v on v.quiz_id = q.id and v.status = 'PUBLISHED'
                    where q.status = 'PUBLISHED' and v.product_settings->>'visibility' = 'PUBLIC'
                    """;
            case USERS -> """
                    select u.id, coalesce(p.alias, u.name) as label, case when u.suspended then 'SUSPENDED' else 'ACTIVE' end status, u.role::text as role
                    from users u left join student_profiles p on p.user_id = u.id
                    """;
            case REPORTS -> """
                    select r.id, coalesce(v.title, 'Quiz') || ' (' || r.reason || ')' as label, r.status, null as role
                    from quiz_reports r left join quiz_versions v on v.quiz_id = r.quiz_id and v.status = 'PUBLISHED'
                    """;
        };
        String scope = " from (" + source + ") entries where strpos(lower(label), lower(:q)) > 0";
        long total = jdbc.sql("select count(*)" + scope).param("q", search.strip()).query(Long.class).single();
        var rows = jdbc.sql("select *" + scope + " order by lower(label), id limit :size offset :offset")
                .param("q", search.strip()).param("size", size).param("offset", (long) page * size)
                .query((rs, i) -> new Entry(rs.getObject("id", UUID.class), rs.getString("label"), rs.getString("status"),
                        rs.getString("role"))).list();
        return CatalogReader.pagination(rows, page, size, total);
    }

    public void moderate(UUID admin, UUID id, Moderate input) {
        var before = jdbc.sql("""
                select q.owner_id, q.public_hidden from quizzes q join quiz_versions v on v.quiz_id = q.id
                where q.id = :id and q.status = 'PUBLISHED' and v.status = 'PUBLISHED'
                    and v.product_settings->>'visibility' = 'PUBLIC' for update of q
                """).param("id", id).query((rs, row) -> new Owned(rs.getObject(1, UUID.class), rs.getBoolean(2)))
                .optional().orElseThrow(() -> new ResourceNotFoundException("Public quiz not found"));
        boolean hidden = input.status() == Visibility.HIDDEN;
        if (before.hidden() == hidden) {
            return;
        }
        jdbc.sql("update quizzes set public_hidden = :hidden where id = :id").param("hidden", hidden).param("id", id).update();
        var action = jdbc.sql("""
                insert into quiz_moderation (quiz_id, admin_id, hidden, reason) values (:id,:admin,:hidden,:reason) returning id
                """).param("id", id).param("admin", admin).param("hidden", hidden).param("reason", input.reason().strip()).query(UUID.class).single();
        notifications.add(before.owner(), Notifications.Type.QUIZ_MODERATION_NOTICE, id, action.toString());
    }

    public Entry accountStatus(UUID admin, UUID id, AccountAction input) {
        var before = jdbc.sql("""
                select u.id, coalesce(p.alias, u.name), u.suspended, u.role::text
                from users u left join student_profiles p on p.user_id = u.id
                where u.id = :id and u.role <> 'SUPER_ADMIN' for update of u
                """).param("id", id).query((rs, row) -> new Entry(rs.getObject(1, UUID.class), rs.getString(2),
                (rs.getBoolean(3) ? AccountStatus.SUSPENDED : AccountStatus.ACTIVE).name(), rs.getString(4)))
                .optional().orElseThrow(() -> new ResourceNotFoundException("Manageable account not found"));
        boolean suspended = input.status() == AccountStatus.SUSPENDED;
        if (!before.status().equals(input.status().name())) {
            jdbc.sql("update users set suspended = :suspended, auth_version = auth_version + 1, updated_at = now() where id = :id")
                    .param("id", id).param("suspended", suspended).update();
            if (suspended) {
                jdbc.sql("update refresh_tokens set revoked_at = now() where user_id = :id and revoked_at is null")
                        .param("id", id).update();
            }
            jdbc.sql("""
                    insert into account_moderation (user_id, admin_id, suspended, reason) values (:id, :admin, :value, :reason)
                    """).param("id", id).param("admin", admin).param("value", suspended).param("reason", input.reason().strip()).update();
        }
        return new Entry(id, before.label(), input.status().name(), before.role());
    }

    public void resolve(UUID admin, UUID id, Resolve input) {
        int changed = jdbc.sql("""
                update quiz_reports set status = :status, resolution = :reason, resolved_by = :admin, resolved_at = now()
                where id = :id and status = 'OPEN'
                """).param("id", id).param("status", input.status().name()).param("reason", input.reason().strip()).param("admin", admin).update();
        if (changed == 0) {
            throw new ConflictException("Report is closed or unavailable");
        }
    }

    private record Owned(UUID owner, boolean hidden) {}
}
