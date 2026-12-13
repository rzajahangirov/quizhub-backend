package com.quizapp.backend.repository;

import com.quizapp.backend.dtos.product.LearnerDtos;
import com.quizapp.backend.dtos.product.QuizPolicy;
import com.quizapp.backend.enums.AttemptStatus;
import com.quizapp.backend.payloads.PaginationPayload;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class LearningReader {
    private static final String FROM = """
            from attempts a join quiz_versions v on v.id = a.quiz_version_id
            where a.student_id = :student
            """;
    private static final String OWN_ASSIGNMENTS = """
            from attempts a join assignments x on x.id = a.assignment_id join classrooms c on c.id = x.classroom_id
            where a.student_id = :student
            """;
    private static final String COMPLETED = " and a.status in ('SUBMITTED','TIMED_OUT') and a.grading_status is distinct from 'PENDING'";
    private static final String PERIOD = """
             and (:days = 0 or a.finished_at >= :asOf - make_interval(days => :days))
             and (:category = '' or v.category = :category)
             and (:mode = '' or a.play_mode = :mode)
            """;
    private static final String PERCENT = "100.0 * coalesce(a.earned_points, a.score) / coalesce(a.max_points, a.total_questions)";
    private final JdbcClient jdbc;

    public PaginationPayload<LearnerDtos.AttemptSummary> history(UUID student, String mode, String status, int page, int size) {
        return history(student, mode, status, null, null, page, size);
    }

    public PaginationPayload<LearnerDtos.AttemptSummary> history(UUID student, String mode, String status,
                                                                  UUID classroom, UUID assignment, int page, int size) {
        String scope = FROM + """
                 and (:mode = '' or a.play_mode = :mode) and (:status = '' or a.status::text = :status)
                 and (cast(:assignment as uuid) is null or a.assignment_id = :assignment)
                 and (cast(:classroom as uuid) is null or exists (
                     select from assignments x where x.id = a.assignment_id and x.classroom_id = :classroom
                 ))
                """;
        long total = jdbc.sql("select count(*) " + scope).param("student", student).param("mode", mode).param("status", status)
                .param("classroom", classroom).param("assignment", assignment).query(Long.class).single();
        var values = jdbc.sql("""
                select a.id, v.quiz_id, v.title, v.category, a.play_mode, a.status, a.finished_at,
                       case when a.grading_status is distinct from 'PENDING' then
                           round(100.0 * coalesce(a.earned_points, a.score) / coalesce(a.max_points, a.total_questions), 2) end percent
                """ + scope + " order by a.started_at desc, a.id limit :size offset :offset")
                .param("student", student).param("mode", mode).param("status", status)
                .param("classroom", classroom).param("assignment", assignment).param("size", size)
                .param("offset", (long) page * size)
                .query((rs, index) -> {
                    var date = rs.getTimestamp("finished_at");
                    return new LearnerDtos.AttemptSummary(rs.getObject("id", UUID.class), rs.getObject("quiz_id", UUID.class),
                            rs.getString("title"), rs.getString("category"), QuizPolicy.Mode.valueOf(rs.getString("play_mode")),
                            AttemptStatus.valueOf(rs.getString("status")), rs.getBigDecimal("percent"), date == null ? null : date.toInstant());
                }).list();
        return CatalogReader.pagination(values, page, size, total);
    }

    public LearnerDtos.HistoryFilters historyFilters(UUID student) {
        List<LearnerDtos.HistoryClassroom> classrooms = jdbc.sql(
                "select distinct c.id, c.name " + OWN_ASSIGNMENTS + " order by c.name, c.id")
                .param("student", student).query((rs, n) ->
                        new LearnerDtos.HistoryClassroom(rs.getObject(1, UUID.class), rs.getString(2))).list();
        List<LearnerDtos.HistoryAssignment> assignments = jdbc.sql(
                "select distinct x.id, x.classroom_id, x.title " + OWN_ASSIGNMENTS + " order by x.title, x.id")
                .param("student", student).query((rs, n) ->
                        new LearnerDtos.HistoryAssignment(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3))).list();
        return new LearnerDtos.HistoryFilters(classrooms, assignments);
    }

    public PaginationPayload<LearnerDtos.PersonalRecord> records(UUID student, int page, int size) {
        String scope = FROM + COMPLETED;
        long total = jdbc.sql("select count(distinct v.quiz_id) " + scope).param("student", student).query(Long.class).single();
        var items = jdbc.sql("""
                select * from (
                    select distinct on (v.quiz_id) v.quiz_id, a.id, v.title, v.version_number, a.finished_at,
                    """ + PERCENT + " percent " + scope + """
                    order by v.quiz_id, percent desc, a.finished_at, a.id
                ) best order by finished_at desc, quiz_id limit :size offset :offset
                """).param("student", student).param("size", size).param("offset", (long) page * size)
                .query((rs, n) -> new LearnerDtos.PersonalRecord(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getString(3), rs.getInt(4), rs.getBigDecimal(6).setScale(2, java.math.RoundingMode.HALF_UP),
                        rs.getTimestamp(5).toInstant())).list();
        return CatalogReader.pagination(items, page, size, total);
    }

    public LearnerDtos.Progress progress(UUID student, int days, OffsetDateTime asOf, LearnerDtos.Profile profile, String mode, String category) {
        String scope = FROM + COMPLETED + PERIOD;
        var totals = period(jdbc.sql("""
                select count(*) completed, count(distinct v.quiz_id) unique_quizzes,
                    coalesce(sum((select count(*) from attempt_answers x where x.attempt_id = a.id and x.answered_at is not null)),0) answered,
                    coalesce(sum(a.score),0) correct, avg(100.0 * coalesce(a.earned_points, a.score) / coalesce(a.max_points, a.total_questions)) average,
                    count(*) filter(where a.play_mode = 'PRACTICE') practice,
                    count(*) filter(where a.play_mode = 'ASSESSMENT') assessment,
                    coalesce(sum(a.duration_sec),0) seconds,
                    count(*) filter(where 100.0 * coalesce(a.earned_points, a.score) >= (v.product_settings->>'passingPercent')::numeric * coalesce(a.max_points, a.total_questions)) passed,
                    count(*) filter(where v.product_settings->>'passingPercent' is not null) pass_eligible
                """ + scope), student, days, asOf, mode, category).query((rs, row) -> new Totals(
                rs.getLong("completed"), rs.getLong("unique_quizzes"), rs.getLong("answered"), rs.getLong("correct"),
                rs.getBigDecimal("average"), rs.getLong("practice"), rs.getLong("assessment"), rs.getLong("seconds"),
                rs.getLong("passed"), rs.getLong("pass_eligible"))).single();
        var categories = period(jdbc.sql("select v.category, count(*), round(avg(" + PERCENT + "),2) " + scope
                        + " group by v.category order by count(*) desc, v.category limit 30"), student, days, asOf, mode, category)
                .query((rs, row) -> new LearnerDtos.Category(rs.getString(1), rs.getLong(2), rs.getBigDecimal(3))).list();
        var activity = period(jdbc.sql("select (a.finished_at at time zone 'UTC')::date as activity_date, count(*) " + scope
                        + " group by activity_date order by activity_date desc limit 90"), student, days, asOf, mode, category)
                .query((rs, row) -> new LearnerDtos.Activity(rs.getObject(1, LocalDate.class), rs.getLong(2))).list();
        LocalDate today = asOf.withOffsetSameInstant(ZoneOffset.UTC).toLocalDate();
        long goal = jdbc.sql("""
                select case when :questions then coalesce(sum((select count(*) from attempt_answers x
                    where x.attempt_id = a.id and x.answered_at is not null)), 0) else count(*) end
                from attempts a where a.student_id = :student and a.status in ('SUBMITTED','TIMED_OUT') and a.grading_status is distinct from 'PENDING'
                  and (a.finished_at at time zone 'UTC')::date = :today
                """).param("student", student).param("today", today)
                .param("questions", profile.dailyGoalType() == LearnerDtos.Goal.QUESTIONS).query(Long.class).single();
        int streak = jdbc.sql("""
                with days as (
                    select distinct (finished_at at time zone 'UTC')::date as activity_date
                    from attempts where student_id = :student and status in ('SUBMITTED','TIMED_OUT') and grading_status is distinct from 'PENDING'
                    and (finished_at at time zone 'UTC')::date <= :today
                ), numbered as (
                    select activity_date, activity_date + (row_number() over (order by activity_date desc))::int anchor from days
                )
                select count(*) from numbered where anchor =
                    (select anchor from numbered where activity_date >= :today - 1 order by activity_date desc limit 1)
                """).param("student", student).param("today", today).query(Integer.class).single();
        var accuracy = totals.answered() == 0 ? null
                : java.math.BigDecimal.valueOf(totals.correct()).movePointRight(2)
                        .divide(java.math.BigDecimal.valueOf(totals.answered()), 2, java.math.RoundingMode.HALF_UP);
        return new LearnerDtos.Progress(totals.completed(), totals.unique(), totals.answered(), totals.correct(),
                accuracy, totals.average(), totals.practice(), totals.assessment(), totals.seconds(), streak,
                goal, totals.passed(), totals.passEligible(), categories, activity.reversed());
    }

    private static JdbcClient.StatementSpec period(JdbcClient.StatementSpec stmt, UUID student, int days, OffsetDateTime asOf, String mode, String category) {
        return stmt.param("student", student).param("days", days).param("asOf", asOf).param("mode", mode).param("category", category);
    }

    private record Totals(long completed, long unique, long answered, long correct,
                          java.math.BigDecimal average, long practice, long assessment, long seconds, long passed, long passEligible) {}
}
