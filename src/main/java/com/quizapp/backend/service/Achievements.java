package com.quizapp.backend.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class Achievements {
    private final JdbcClient jdbc;
    private final Clock clock;
    private final Notifications notifications;

    public record Award(String code, Instant earnedAt) {}

    @Transactional
    public List<Award> list(UUID student) {
        OffsetDateTime now = clock.instant().atOffset(ZoneOffset.UTC);
        jdbc.sql("""
                with finalized as (
                    select id, score, assignment_id, earned_points = max_points perfect, (finished_at at time zone 'UTC')::date activity_date
                    from attempts where student_id = :student and grading_status = 'FINALIZED'
                ), dates as (
                    select activity_date from finalized where activity_date is not null group by activity_date
                ), islands as (
                    select activity_date - row_number() over (order by activity_date)::int island from dates
                ), longest as (
                    select coalesce(max(days),0) days from (select count(*) days from islands group by island) s
                ), totals as (
                    select count(*) completed, coalesce(sum(score),0) correct, coalesce(bool_or(perfect),false) perfect,
                           coalesce(bool_or(assignment_id is not null),false) classroom from finalized
                )
                insert into student_achievements (student_id, code, earned_at)
                select :student, code, :now from totals cross join longest
                cross join lateral (values ('FIRST_QUIZ', completed >= 1), ('TEN_QUIZZES', completed >= 10),
                    ('HUNDRED_CORRECT', correct >= 100), ('PERFECT_SCORE', perfect),
                    ('THREE_DAY_STREAK', days >= 3), ('SEVEN_DAY_STREAK', days >= 7), ('CLASSROOM_COMPLETION', classroom),
                    ('LIVE_PARTICIPATION', exists(select from live_participants p join live_sessions s on s.id = p.session_id
                        where p.student_id = :student and s.state = 'FINISHED'))) badges(code, earned)
                where earned on conflict do nothing
                """).param("student", student).param("now", now).update();
        var awards = jdbc.sql("select code, earned_at from student_achievements where student_id = :student order by earned_at, code")
                .param("student", student).query((rs, row) -> new Award(rs.getString("code"), rs.getTimestamp("earned_at").toInstant()))
                .list();
        awards.forEach(award -> notifications.add(student, Notifications.Type.ACHIEVEMENT_EARNED, null, award.code()));
        return awards;
    }
}
