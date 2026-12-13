package com.quizapp.backend.service;

import com.quizapp.backend.exception.ConflictException;
import com.quizapp.backend.exception.ResourceNotFoundException;
import com.quizapp.backend.payloads.PaginationPayload;
import com.quizapp.backend.repository.CatalogReader;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

@Service
@Transactional
@RequiredArgsConstructor
public class Classrooms {
    private final JdbcClient jdbc;
    private final Notifications notifications;

    public enum Join { OPEN, APPROVAL }
    public enum MemberStatus { PENDING, ACTIVE, REMOVED, LEFT }
    public record Input(@NotBlank @Size(max = 100) String name, @Size(max = 1000) String description, @NotNull Join joinPolicy) {}
    public record Invitation(@NotBlank @Pattern(regexp = "[A-Fa-f0-9]{12}") String code) {}
    public record Membership(@NotNull MemberStatus status) {}
    public record Room(UUID id, String name, String description, String status, Join joinPolicy, String inviteCode,
                       MemberStatus membership) {}
    public record Member(UUID id, String alias, MemberStatus status) {}

    @Transactional(readOnly = true)
    public PaginationPayload<Room> list(UUID actor, boolean teacher, int page, int size) {
        var scope = teacher ? " from classrooms c where c.owner_id = :actor"
                : " from classrooms c join classroom_members m on m.classroom_id = c.id where m.student_id = :actor and m.status in ('ACTIVE','PENDING')";
        var total = jdbc.sql("select count(*)" + scope).param("actor", actor).query(Long.class).single();
        var selection = teacher ? "select c.*, null membership" : "select c.*, m.status membership";
        var result = jdbc.sql(selection + scope + " order by c.status, lower(c.name), c.id limit :size offset :offset")
                .param("actor", actor).param("size", size).param("offset", (long) page * size)
                .query((rs, i) -> room(rs, teacher)).list();
        return CatalogReader.pagination(result, page, size, total);
    }

    public Room create(UUID owner, Input input) {
        UUID id = UUID.randomUUID();
        String description = input.description() == null ? "" : input.description().strip();
        for (int i = 0; i < 5; i++) {
            int inserted = jdbc.sql("""
                    insert into classrooms (id, owner_id, name, description, join_policy, invite_code)
                    values (:id, :owner, :name, :description, :policy, :code) on conflict (invite_code) do nothing
                    """).param("id", id).param("owner", owner).param("name", input.name().strip())
                    .param("description", description).param("policy", input.joinPolicy().name()).param("code", code()).update();
            if (inserted == 1) {
                return owned(owner, id, false);
            }
        }
        throw new ConflictException("Could not allocate a classroom invite");
    }

    @Transactional(readOnly = true)
    public Room get(UUID actor, boolean teacher, UUID id) {
        if (teacher) {
            return owned(actor, id, false);
        }
        return jdbc.sql("""
                select c.*, m.status membership from classrooms c join classroom_members m on m.classroom_id = c.id
                where c.id = :id and m.student_id = :actor and m.status in ('ACTIVE','PENDING')
                """).param("id", id).param("actor", actor).query((rs, i) -> room(rs, false)).optional().orElseThrow(Classrooms::missing);
    }

    public Room rotate(UUID owner, UUID id) {
        requireActive(owned(owner, id, true));
        jdbc.sql("update classrooms set invite_code = :code where id = :id").param("id", id).param("code", code()).update();
        return owned(owner, id, false);
    }

    public Room archive(UUID owner, UUID id) {
        owned(owner, id, true);
        jdbc.sql("update classrooms set status = 'ARCHIVED' where id = :id").param("id", id).update();
        return owned(owner, id, false);
    }

    public Room update(UUID owner, UUID id, Input input) {
        requireActive(owned(owner, id, true));
        jdbc.sql("update classrooms set name = :name, description = :description, join_policy = :policy where id = :id")
                .param("name", input.name().strip()).param("description", input.description() == null ? "" : input.description().strip())
                .param("policy", input.joinPolicy().name()).param("id", id).update();
        return owned(owner, id, false);
    }

    public Room join(UUID student, Invitation invitation) {
        var room = jdbc.sql("select c.*, null membership from classrooms c where invite_code = upper(:code) and status = 'ACTIVE' for update")
                .param("code", invitation.code()).query((rs, i) -> room(rs, false)).optional().orElseThrow(Classrooms::missing);
        jdbc.sql("""
                insert into classroom_members (classroom_id, student_id, status) values (:id, :student, :status)
                on conflict (classroom_id, student_id) do update set status = excluded.status where classroom_members.status = 'LEFT'
                """).param("id", room.id()).param("student", student)
                .param("status", room.joinPolicy() == Join.OPEN ? "ACTIVE" : "PENDING").update();
        return get(student, false, room.id());
    }

    public void leave(UUID student, UUID id) {
        get(student, false, id);
        jdbc.sql("update classroom_members set status = 'LEFT' where classroom_id = :id and student_id = :student and status in ('PENDING','ACTIVE')")
                .param("id", id).param("student", student).update();
    }

    @Transactional(readOnly = true)
    public PaginationPayload<Member> members(UUID owner, UUID id, int page, int size) {
        owned(owner, id, false);
        var total = jdbc.sql("select count(*) from classroom_members where classroom_id = :id").param("id", id).query(Long.class).single();
        var rows = jdbc.sql("""
                select p.user_id, p.alias, m.status from classroom_members m join student_profiles p on p.user_id = m.student_id
                where m.classroom_id = :id order by lower(p.alias), p.user_id limit :size offset :offset
                """).param("id", id).param("size", size).param("offset", (long) page * size)
                .query((rs, i) -> new Member(rs.getObject(1, UUID.class), rs.getString(2), MemberStatus.valueOf(rs.getString(3)))).list();
        return CatalogReader.pagination(rows, page, size, total);
    }

    public void membership(UUID owner, UUID id, UUID student, Membership input) {
        requireActive(owned(owner, id, true));
        String source = switch (input.status()) {
            case ACTIVE -> "('PENDING','ACTIVE')";
            case REMOVED -> "('PENDING','ACTIVE','REMOVED')";
            default -> throw new ConflictException("Invalid teacher membership transition");
        };
        int change = jdbc.sql("update classroom_members set status = :status where classroom_id = :id and student_id = :student and status in " + source)
                .param("id", id).param("student", student).param("status", input.status().name()).update();
        if (change != 1) {
            throw new ResourceNotFoundException("Pending or active membership not found");
        }
        if (input.status() == MemberStatus.ACTIVE) {
            notifications.add(student, Notifications.Type.CLASSROOM_APPROVED, id, id.toString());
        }
    }

    public Room owned(UUID owner, UUID id, boolean lock) {
        return jdbc.sql("select c.*, null membership from classrooms c where c.id = :id and c.owner_id = :owner"
                        + (lock ? " for update" : ""))
                .param("id", id).param("owner", owner).query((rs, i) -> room(rs, true)).optional().orElseThrow(Classrooms::missing);
    }

    static void requireActive(Room room) {
        if (!room.status().equals("ACTIVE")) {
            throw new ConflictException("Classroom is archived");
        }
    }

    private static Room room(ResultSet rs, boolean teacher) throws SQLException {
        String membership = rs.getString("membership");
        return new Room(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("description"),
                rs.getString("status"), Join.valueOf(rs.getString("join_policy")), teacher ? rs.getString("invite_code") : null,
                membership == null ? null : MemberStatus.valueOf(membership));
    }

    private static String code() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(java.util.Locale.ROOT);
    }

    private static ResourceNotFoundException missing() {
        return new ResourceNotFoundException("Classroom not found");
    }
}
