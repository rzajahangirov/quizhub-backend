package com.quizapp.backend.repository;

import com.quizapp.backend.dtos.analytics.AnalyticsDtos;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class AnalyticsRepository {
    private final JdbcClient jdbc;

    public Totals totals(UUID versionId) {
        return jdbc.sql("""
                select count(*) completed, max(score) best,
                    avg(coalesce(earned_points, score) * 100.0 / coalesce(max_points, total_questions)) average_percent,
                    count(*) filter (where coalesce(earned_points, score) * 100 < coalesce(max_points, total_questions) * 50) below50,
                    count(*) filter (where coalesce(earned_points, score) * 100 >= coalesce(max_points, total_questions) * 50
                                       and coalesce(earned_points, score) * 100 < coalesce(max_points, total_questions) * 80) middle,
                    count(*) filter (where coalesce(earned_points, score) * 100 >= coalesce(max_points, total_questions) * 80) at_least80
                from attempts
                where quiz_version_id = :version and status in ('SUBMITTED', 'TIMED_OUT') and grading_status is distinct from 'PENDING' and assignment_id is null
                """).param("version", versionId).query((rs, row) ->
                new Totals(rs.getLong("completed"), rs.getObject("best", Integer.class),
                        rs.getBigDecimal("average_percent"), rs.getLong("below50"),
                        rs.getLong("middle"), rs.getLong("at_least80"))).single();
    }

    public List<AnalyticsDtos.QuestionStats> hardest(UUID versionId) {
        return jdbc.sql("""
                select q.id, q.text, q.position, count(*) completed,
                    count(*) filter (where aa.is_correct is not true) incorrect_or_blank,
                    count(*) filter (where aa.is_correct is not true) * 100.0 / count(*) error_rate
                from questions q
                join attempt_answers aa on aa.question_id = q.id and aa.quiz_version_id = q.quiz_version_id
                join attempts a on a.id = aa.attempt_id and a.quiz_version_id = aa.quiz_version_id
                where q.quiz_version_id = :version and a.status in ('SUBMITTED', 'TIMED_OUT') and a.grading_status is distinct from 'PENDING' and a.assignment_id is null
                group by q.id, q.text, q.position
                order by error_rate desc, q.position, q.id
                """).param("version", versionId).query((rs, row) -> new AnalyticsDtos.QuestionStats(
                rs.getObject("id", UUID.class), rs.getString("text"), rs.getInt("position"),
                rs.getLong("incorrect_or_blank"), rs.getLong("completed"),
                rs.getBigDecimal("error_rate").setScale(2, java.math.RoundingMode.HALF_UP))).list();
    }

    public record Totals(long count, Integer best, java.math.BigDecimal average,
                         long below50, long middle, long atLeast80) {
    }
}
