package com.quizapp.backend.service;

import com.quizapp.backend.dtos.attempt.AttemptDtos;
import com.quizapp.backend.exception.BusinessRuleException;
import com.quizapp.backend.exception.ConflictException;
import com.quizapp.backend.exception.ResourceNotFoundException;
import com.quizapp.backend.payloads.PaginationPayload;
import com.quizapp.backend.repository.CatalogReader;
import com.quizapp.backend.repository.QuizVersionRepository;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@Transactional
@RequiredArgsConstructor
public class ClassAssignments {
    private final JdbcClient jdbc;
    private final Classrooms rooms;
    private final QuizVersionRepository versions;
    private final PlayService play;
    private final Clock clock;
    private final Notifications notifications;

    public enum Policy { BEST, LATEST }
    public enum Status { DRAFT, PUBLISHED, CLOSED, ARCHIVED }
    public enum GradeState { MISSING, IN_PROGRESS, PENDING, FINAL, EXCUSED }
    public record Input(@NotBlank @Size(max = 100) String title, @Size(max = 2000) String instructions,
                        @NotNull UUID quizVersionId, Instant openAt, Instant dueAt, Instant lateUntil,
                        @Min(1) @Max(100) Integer attemptsAllowed, Policy gradePolicy) {}
    public record Assignment(UUID id, UUID classroomId, UUID quizVersionId, String title, String instructions,
                             Status status, Instant openAt, Instant dueAt, Instant lateUntil, int attemptsAllowed, Policy gradePolicy) {
        Instant cutoff() {
            return lateUntil == null ? dueAt : lateUntil;
        }
    }
    public record Grade(UUID assignmentId, GradeState state, BigDecimal percent, int attempts, boolean late,
                        BigDecimal earnedPoints, Integer maxPoints) {}
    public record Submission(UUID id, String status, String gradingStatus, BigDecimal percent, BigDecimal earnedPoints,
                             Integer maxPoints, Instant finishedAt, boolean selected) {}
    public record GradeDetail(Grade grade, Policy policy, List<Submission> submissions) {}
    public record ExportRow(String alias, String title, Grade grade) {}
    public record Recipient(@NotNull UUID studentId, Boolean excused) {}
    public record Result(UUID studentId, String alias, Grade grade) {}
    public record Column(UUID id, String title) {}
    public record Student(UUID id, String alias, List<Grade> grades) {}
    public record Gradebook(List<Column> assignments, PaginationPayload<Student> students) {}
    public record Started(UUID attemptId, String attemptToken, Instant serverTime, Instant expiresAt,
                          AttemptDtos.QuizSnapshot quiz, List<AttemptDtos.Question> questions, String code) {}

    @Transactional(readOnly = true)
    public PaginationPayload<Assignment> list(UUID actor, boolean teacher, UUID room, int page, int size) {
        rooms.get(actor, teacher, room);
        var scope = teacher ? " from assignments a where a.classroom_id = :room"
                : " from assignments a join assignment_recipients r on r.assignment_id = a.id"
                + " where a.classroom_id = :room and r.student_id = :student and a.status <> 'DRAFT'";
        var params = teacher ? Map.of("room", room) : Map.of("room", room, "student", actor);
        long total = jdbc.sql("select count(*) " + scope).params(params).query(Long.class).single();
        var rows = jdbc.sql("select a.* " + scope + " order by a.open_at nulls last, lower(a.title), a.id limit :size offset :offset")
                .params(params).param("size", size).param("offset", (long) page * size).query(this::assignment).list();
        return CatalogReader.pagination(rows, page, size, total);
    }

    @Transactional(readOnly = true)
    public Assignment get(UUID actor, boolean teacher, UUID id) {
        String scope = teacher ? " join classrooms c on c.id = a.classroom_id where c.owner_id = :actor"
                : " join assignment_recipients r on r.assignment_id = a.id where r.student_id = :actor and a.status <> 'DRAFT'";
        return jdbc.sql("select a.* from assignments a" + scope + " and a.id = :id").param("id", id).param("actor", actor)
                .query(this::assignment).optional().orElseThrow(ClassAssignments::missing);
    }

    public Assignment create(UUID owner, UUID room, Input input) {
        Classrooms.requireActive(rooms.owned(owner, room, true));
        dates(input);
        verifyVersion(owner, input.quizVersionId());
        UUID id = UUID.randomUUID();
        return values(jdbc.sql("""
                insert into assignments (id, classroom_id, quiz_version_id, title, instructions, open_at,
                    due_at, late_until, attempts_allowed, grade_policy)
                values (:id, :room, :version, :title, :instructions, :opens, :due, :late, :limit, :policy) returning *
                """), id, input).param("room", room).query(this::assignment).single();
    }

    public Assignment update(UUID owner, UUID id, Input input) {
        var existing = ownerLock(owner, id);
        Classrooms.requireActive(rooms.owned(owner, existing.classroomId(), false));
        if (existing.status() != Status.DRAFT) {
            throw new ConflictException("Only a draft assignment can be edited");
        }
        dates(input);
        verifyVersion(owner, input.quizVersionId());
        return values(jdbc.sql("""
                update assignments set quiz_version_id = :version, title = :title, instructions = :instructions,
                    open_at = :opens, due_at = :due, late_until = :late, attempts_allowed = :limit, grade_policy = :policy
                where id = :id returning *
                """), id, input).query(this::assignment).single();
    }

    public Assignment state(UUID owner, UUID id, Status status) {
        var existing = ownerLock(owner, id);
        if (existing.status() == status) {
            return existing;
        }
        switch (status) {
            case PUBLISHED -> {
                Classrooms.requireActive(rooms.owned(owner, existing.classroomId(), true));
                require(existing, Status.DRAFT);
                jdbc.sql("""
                        insert into assignment_recipients (assignment_id, student_id)
                        select :id, student_id from classroom_members where classroom_id = :room and status = 'ACTIVE'
                        on conflict do nothing
                        """).param("id", id).param("room", existing.classroomId()).update();
                notifications.assignment(id);
            }
            case CLOSED -> require(existing, Status.PUBLISHED);
            case ARCHIVED -> {
                if (existing.status() != Status.DRAFT && existing.status() != Status.CLOSED) {
                    throw new ConflictException("Close the assignment before archiving it");
                }
            }
            default -> throw new ConflictException("Assignments cannot return to draft");
        }
        return jdbc.sql("update assignments set status = :status where id = :id returning *").param("id", id)
                .param("status", status.name()).query(this::assignment).single();
    }

    public Started start(UUID student, UUID id) {
        var assignment = jdbc.sql("""
                select a.* from assignments a join assignment_recipients r on r.assignment_id = a.id
                join classroom_members m on m.classroom_id = a.classroom_id and m.student_id = r.student_id
                where a.id = :id and r.student_id = :student and not r.excused and m.status = 'ACTIVE'
                for update of a, r, m
                """).param("id", id).param("student", student).query(this::assignment).optional().orElseThrow(ClassAssignments::missing);
        Instant now = clock.instant();
        Instant cutoff = assignment.cutoff();
        if (assignment.status() != Status.PUBLISHED || assignment.openAt() != null && now.isBefore(assignment.openAt())
                || cutoff != null && !now.isBefore(cutoff)) {
            throw new ConflictException("Assignment is closed to new attempts");
        }
        var counts = jdbc.sql("""
                select count(*) started, count(*) filter (where status = 'IN_PROGRESS') active
                from attempts where assignment_id = :id and student_id = :student
                """).param("id", id).param("student", student)
                .query((rs, i) -> new long[]{rs.getLong("started"), rs.getLong("active")}).single();
        if (counts[1] != 0 || counts[0] >= assignment.attemptsAllowed()) {
            throw new ConflictException("An active attempt exists or the assignment limit was reached");
        }
        var version = versions.findById(assignment.quizVersionId()).orElseThrow(ClassAssignments::missing);
        var started = play.startAssigned(version, student, id, cutoff);
        return new Started(started.attemptId(), started.attemptToken(), started.serverTime(), started.expiresAt(), started.quiz(),
                started.questions(), version.getQuiz().getCode());
    }

    @Transactional(readOnly = true)
    public Grade grade(UUID student, UUID id) {
        return jdbc.sql(GRADE_SQL + " where r.assignment_id = :assignment and r.student_id = :student")
                .param("assignment", id).param("student", student).query(this::grade).optional().orElseThrow(ClassAssignments::missing);
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public GradeDetail gradeDetails(UUID actor, boolean teacher, UUID id, UUID student) {
        if (teacher) get(actor, true, id);
        var evidence = jdbc.sql(GRADE_SQL + " where r.assignment_id = :assignment and r.student_id = :student")
                .param("assignment", id).param("student", student)
                .query((rs, index) -> new GradeDetail(grade(rs, index), Policy.valueOf(rs.getString("grade_policy")), List.of()))
                .optional().orElseThrow(ClassAssignments::missing);
        var rows = jdbc.sql("""
                select id, status::text, grading_status, finished_at, earned_points, max_points,
                       round(100.0 * earned_points / max_points, 2) pct,
                       first_value(id) over (
                           order by (status = 'ABANDONED'),
                               case when :policy = 'BEST' then earned_points / max_points end desc nulls last,
                               coalesce(finished_at, started_at) desc, id
                       ) as picked
                from attempts where assignment_id = :assignment and student_id = :student
                order by coalesce(finished_at, started_at) desc, id
                """).param("assignment", id).param("student", student).param("policy", evidence.policy().name())
                .query((rs, index) -> {
                    UUID attemptId = rs.getObject("id", UUID.class);
                    String status = rs.getString("status");
                    String grading = rs.getString("grading_status");
                    boolean finalized = "FINALIZED".equals(grading);
                    return new Submission(attemptId, status, grading, finalized ? rs.getBigDecimal("pct") : null,
                            finalized ? rs.getBigDecimal("earned_points") : null, rs.getObject("max_points", Integer.class),
                            instant(rs, "finished_at"), !status.equals("ABANDONED") && evidence.grade().state() != GradeState.EXCUSED
                            && attemptId.equals(rs.getObject("picked", UUID.class)));
                }).list();
        return new GradeDetail(evidence.grade(), evidence.policy(), rows);
    }

    @Transactional(readOnly = true)
    public List<ExportRow> exportRows(UUID owner, UUID room) {
        rooms.owned(owner, room, false);
        var rows = jdbc.sql(GRADE_SQL + """
                where a.classroom_id = :room and a.status <> 'DRAFT'
                order by lower(p.alias), p.user_id, lower(a.title), a.id limit 5001
                """).param("room", room)
                .query((rs, index) -> new ExportRow(rs.getString("alias"), rs.getString("assignment_title"), grade(rs, index))).list();
        if (rows.size() > 5000) throw new BusinessRuleException("Classroom export is limited to 5,000 grade rows");
        return rows;
    }

    @Transactional(readOnly = true)
    public Gradebook gradebook(UUID owner, UUID room, int page, int size) {
        rooms.owned(owner, room, false);
        var columns = jdbc.sql("select id, title from assignments where classroom_id = :room and status <> 'DRAFT' order by lower(title), id")
                .param("room", room).query((rs, i) -> new Column(rs.getObject(1, UUID.class), rs.getString(2))).list();
        String students = """
                from student_profiles p where exists(select from classroom_members m where m.classroom_id = :room and m.student_id = p.user_id and m.status = 'ACTIVE')
                or exists(select from assignment_recipients r join assignments a on a.id = r.assignment_id
                          where a.classroom_id = :room and r.student_id = p.user_id)
                """;
        long count = jdbc.sql("select count(*) " + students).param("room", room).query(Long.class).single();
        var roster = jdbc.sql("select p.user_id, p.alias " + students + " order by lower(p.alias), p.user_id limit :size offset :offset")
                .param("room", room).param("size", size).param("offset", (long) page * size)
                .query((rs, i) -> new Student(rs.getObject(1, UUID.class), rs.getString(2), List.of())).list();
        if (roster.isEmpty()) {
            return new Gradebook(columns, CatalogReader.pagination(roster, page, size, count));
        }
        var grades = jdbc.sql(GRADE_SQL + " where a.classroom_id = :room and r.student_id in (:students)")
                .param("room", room).param("students", roster.stream().map(Student::id).toList())
                .query((rs, i) -> Map.entry(rs.getObject("student_id", UUID.class), grade(rs, i))).list().stream()
                .collect(java.util.stream.Collectors.groupingBy(Map.Entry::getKey,
                        java.util.stream.Collectors.mapping(Map.Entry::getValue, java.util.stream.Collectors.toList())));
        var enriched = roster.stream().map(student -> new Student(student.id(), student.alias(),
                grades.getOrDefault(student.id(), List.of()))).toList();
        return new Gradebook(columns, CatalogReader.pagination(enriched, page, size, count));
    }

    @Transactional(readOnly = true)
    public PaginationPayload<Result> results(UUID owner, UUID id, int page, int size) {
        get(owner, true, id);
        long total = jdbc.sql("select count(*) from assignment_recipients where assignment_id = :id")
                .param("id", id).query(Long.class).single();
        var rows = jdbc.sql(GRADE_SQL + " where a.id = :id order by lower(p.alias), p.user_id limit :size offset :offset")
                .param("id", id).param("size", size).param("offset", (long) page * size)
                .query((rs, row) -> new Result(rs.getObject("student_id", UUID.class), rs.getString("alias"), grade(rs, row))).list();
        return CatalogReader.pagination(rows, page, size, total);
    }

    public void recipient(UUID owner, UUID id, Recipient input, boolean add) {
        var assignment = ownerLock(owner, id);
        require(assignment, Status.PUBLISHED);
        if (add) {
            int active = jdbc.sql("""
                    insert into assignment_recipients (assignment_id, student_id)
                    select :id, m.student_id from classroom_members m
                    where m.classroom_id = :room and m.student_id = :student and m.status = 'ACTIVE'
                    on conflict (assignment_id, student_id) do update set student_id = excluded.student_id
                    """).param("id", id).param("room", assignment.classroomId()).param("student", input.studentId()).update();
            if (active == 0) {
                throw new ResourceNotFoundException("Active student membership not found");
            }
            notifications.add(input.studentId(), Notifications.Type.ASSIGNMENT_PUBLISHED, id, id.toString());
        } else {
            if (input.excused() == null) {
                throw new BusinessRuleException("Recipient excused state is required");
            }
            int rows = jdbc.sql("update assignment_recipients set excused = :excused where assignment_id = :id and student_id = :student")
                    .param("id", id).param("student", input.studentId()).param("excused", input.excused()).update();
            if (rows == 0) {
                throw new ResourceNotFoundException("Assignment recipient not found");
            }
        }
    }

    @Transactional(readOnly = true)
    public String csv(UUID owner, UUID room) {
        var output = new StringBuilder("student,assignment,state,percent,attempts,late\r\n");
        for (int page = 0; ; page++) {
            var book = gradebook(owner, room, page, 100);
            Map<UUID, String> titles = book.assignments().stream().collect(java.util.stream.Collectors.toMap(Column::id, Column::title));
            for (Student student : book.students().getContent()) {
                for (Grade grade : student.grades()) {
                    output.append(CsvResults.cell(student.alias())).append(',').append(CsvResults.cell(titles.get(grade.assignmentId())))
                            .append(',').append(grade.state()).append(',').append(grade.percent() == null ? "" : grade.percent())
                            .append(',').append(grade.attempts()).append(',').append(grade.late()).append("\r\n");
                }
            }
            if (page + 1 >= book.students().getTotalPages()) {
                return output.toString();
            }
        }
    }

    private static final String GRADE_SQL = """
            select r.assignment_id, r.student_id, p.alias, r.excused, a.due_at, a.title assignment_title, a.grade_policy, marks.n, picked.status, picked.grading_status, picked.finished_at,
                picked.earned_points, picked.max_points, round(100.0 * picked.earned_points / picked.max_points,2) pct
            from assignment_recipients r join assignments a on a.id = r.assignment_id
            join student_profiles p on p.user_id = r.student_id
            cross join lateral (
                select count(*) n from attempts t where t.assignment_id = a.id and t.student_id = r.student_id
            ) marks
            left join lateral (
                select t.* from attempts t where t.assignment_id = a.id and t.student_id = r.student_id and t.status <> 'ABANDONED'
                order by case when a.grade_policy = 'BEST' then t.earned_points / t.max_points end desc nulls last,
                    coalesce(t.finished_at, t.started_at) desc, t.id asc limit 1
            ) picked on true
            """;

    private Grade grade(ResultSet rs, int row) throws SQLException {
        String status = rs.getString("status");
        GradeState state = rs.getBoolean("excused") ? GradeState.EXCUSED : status == null ? GradeState.MISSING
                : status.equals("IN_PROGRESS") ? GradeState.IN_PROGRESS : "FINALIZED".equals(rs.getString("grading_status"))
                ? GradeState.FINAL : GradeState.PENDING;
        Instant due = instant(rs, "due_at");
        Instant completed = instant(rs, "finished_at");
        boolean late = due != null && completed != null && completed.isAfter(due);
        return new Grade(rs.getObject("assignment_id", UUID.class), state, state == GradeState.FINAL ? rs.getBigDecimal("pct") : null,
                rs.getInt("n"), late, state == GradeState.FINAL ? rs.getBigDecimal("earned_points") : null,
                state == GradeState.FINAL ? rs.getObject("max_points", Integer.class) : null);
    }

    private Assignment ownerLock(UUID owner, UUID id) {
        return jdbc.sql("""
                select a.* from assignments a join classrooms c on c.id = a.classroom_id
                where a.id = :id and c.owner_id = :owner for update of a
                """).param("id", id).param("owner", owner).query(this::assignment).optional().orElseThrow(ClassAssignments::missing);
    }

    private void verifyVersion(UUID owner, UUID version) {
        boolean allowed = jdbc.sql("""
                select exists(select from quiz_versions v join quizzes q on q.id = v.quiz_id
                    where v.id = :version and q.owner_id = :owner and v.status in ('PUBLISHED','SUPERSEDED'))
                """).param("version", version).param("owner", owner).query(Boolean.class).single();
        if (!allowed) {
            throw new ResourceNotFoundException("Published quiz version not found");
        }
    }

    private static void require(Assignment assignment, Status before) {
        if (assignment.status() != before) {
            throw new ConflictException("Invalid assignment state transition");
        }
    }

    private static void dates(Input input) {
        if (input.openAt() != null && input.dueAt() != null && !input.openAt().isBefore(input.dueAt())
                || input.lateUntil() != null && (input.dueAt() == null || !input.dueAt().isBefore(input.lateUntil()))) {
            throw new BusinessRuleException("Assignment opening, due and late dates must be ordered");
        }
    }

    private JdbcClient.StatementSpec values(JdbcClient.StatementSpec query, UUID id, Input input) {
        return query.param("id", id).param("version", input.quizVersionId()).param("title", input.title().strip())
                .param("instructions", input.instructions() == null ? "" : input.instructions().strip())
                .param("opens", offset(input.openAt()), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                .param("due", offset(input.dueAt()), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                .param("late", offset(input.lateUntil()), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                .param("limit", input.attemptsAllowed() == null ? 1 : input.attemptsAllowed())
                .param("policy", input.gradePolicy() == null ? Policy.BEST.name() : input.gradePolicy().name());
    }

    private Assignment assignment(ResultSet rs, int row) throws SQLException {
        return new Assignment(rs.getObject("id", UUID.class), rs.getObject("classroom_id", UUID.class),
                rs.getObject("quiz_version_id", UUID.class), rs.getString("title"), rs.getString("instructions"),
                Status.valueOf(rs.getString("status")), instant(rs, "open_at"), instant(rs, "due_at"), instant(rs, "late_until"),
                rs.getInt("attempts_allowed"), Policy.valueOf(rs.getString("grade_policy")));
    }

    private static OffsetDateTime offset(Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(ResultSet rs, String key) throws SQLException {
        var value = rs.getObject(key, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static ResourceNotFoundException missing() {
        return new ResourceNotFoundException("Assignment not found");
    }
}
