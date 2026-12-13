package com.quizapp.backend.service;

import com.quizapp.backend.dtos.product.QuizPolicy;
import com.quizapp.backend.enums.VersionStatus;
import com.quizapp.backend.exception.BusinessRuleException;
import com.quizapp.backend.exception.ResourceNotFoundException;
import com.quizapp.backend.repository.QuizVersionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import tools.jackson.databind.ObjectMapper;
import com.quizapp.backend.dtos.product.TypedQuestion;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class QuizReportData {
    private static final String CTE = """
            with selected as (
                select a.*, case when a.status in ('SUBMITTED','TIMED_OUT') and a.grading_status is distinct from 'PENDING'
                         then 100.0 * coalesce(a.earned_points, a.score) / coalesce(a.max_points, a.total_questions) end pct
                from attempts a left join assignments x on x.id = a.assignment_id
                where a.quiz_version_id = :version and (:mode = '' or a.play_mode = :mode)
                    and (cast(:classroom as uuid) is null and cast(:assignment as uuid) is null and a.assignment_id is null
                            or cast(:classroom as uuid) is not null and x.classroom_id = :classroom
                            or cast(:classroom as uuid) is null and cast(:assignment as uuid) is not null and x.id = :assignment)
                    and (cast(:assignment as uuid) is null or x.id = :assignment)
                    and (cast(:from as timestamptz) is null or a.started_at >= :from) and (cast(:to as timestamptz) is null or a.started_at < :to)
            )
            """;
    private final QuizDraftAccess access;
    private final QuizVersionRepository versions;
    private final JdbcClient jdbc;
    private final ObjectMapper json;

    public record Filter(UUID versionId, QuizPolicy.Mode mode, UUID classroomId, UUID assignmentId, Instant from, Instant to) {}
    public record Day(String date, long completed, BigDecimal averagePercent) {}
    public record Summary(UUID versionId, long started, long completed, long active, long abandoned, long pending, long learners,
                          long guests, BigDecimal averagePercent, BigDecimal bestPercent, BigDecimal medianPercent,
                          BigDecimal meanDurationSeconds, BigDecimal medianDurationSeconds, long passes, long passEligible,
                          long presented, long correct, long partial, long blank, List<Day> trend) {}
    public record OptionCount(UUID id, String text, long selected) {}
    public record OptionDistribution(UUID questionId, int position, String text, long presented, long blank,
                                     List<OptionCount> options) {}
    public record Row(UUID id, String alias, String status, String mode, BigDecimal points, int maxPoints, BigDecimal percent,
                      Integer duration, Instant started, Instant completed) {}

    public Summary summary(UUID teacher, UUID quiz, Filter filter) {
        UUID version = select(teacher, quiz, filter);
        var totals = scoped(CTE + """
                select count(*) started, count(pct) completed, count(*) filter(where selected.status = 'IN_PROGRESS') active,
                    count(*) filter(where selected.status = 'ABANDONED') abandoned, count(*) filter(where grading_status = 'PENDING') pending,
                    count(distinct student_id) filter(where pct is not null) learners,
                    count(*) filter(where student_id is null and pct is not null) guests,
                    round(avg(pct),2) average, round(max(pct),2) best,
                    round((percentile_cont(0.5) within group (order by pct))::numeric,2) median,
                    round(avg(duration_sec) filter(where pct is not null),2) mean_duration,
                    round((percentile_cont(0.5) within group (order by duration_sec) filter(where pct is not null))::numeric,2) median_duration,
                    count(*) filter(where pct >= (v.product_settings->>'passingPercent')::numeric) passes,
                    count(*) filter(where pct is not null and v.product_settings->>'passingPercent' is not null) pass_eligible
                from selected left join quiz_versions v on v.id = selected.quiz_version_id
                """, version, filter).query((rs, i) -> new Summary(version, rs.getLong("started"), rs.getLong("completed"),
                rs.getLong("active"), rs.getLong("abandoned"), rs.getLong("pending"), rs.getLong("learners"), rs.getLong("guests"),
                rs.getBigDecimal("average"), rs.getBigDecimal("best"), rs.getBigDecimal("median"), rs.getBigDecimal("mean_duration"),
                rs.getBigDecimal("median_duration"), rs.getLong("passes"), rs.getLong("pass_eligible"), 0, 0, 0, 0, List.of())).single();
        var answers = scoped(CTE + """
                select count(*) presented, count(*) filter(where x.is_correct is true) correct,
                    count(*) filter(where x.is_correct is false and x.earned_points > 0) partial,
                    count(*) filter(where x.answered_at is null) blank
                from selected s join attempt_answers x on x.attempt_id = s.id where s.pct is not null
                """, version, filter).query((rs, i) -> new long[]{rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4)}).single();
        var trend = scoped(CTE + """
                select (finished_at at time zone 'UTC')::date as activity_date, count(*), round(avg(pct),2)
                from selected where pct is not null group by activity_date order by activity_date desc limit 90
                """, version, filter).query((rs, i) -> new Day(rs.getString(1), rs.getLong(2), rs.getBigDecimal(3))).list().reversed();
        return new Summary(version, totals.started(), totals.completed(), totals.active(), totals.abandoned(), totals.pending(),
                totals.learners(), totals.guests(), totals.averagePercent(), totals.bestPercent(), totals.medianPercent(),
                totals.meanDurationSeconds(), totals.medianDurationSeconds(), totals.passes(), totals.passEligible(), answers[0],
                answers[1], answers[2], answers[3], trend);
    }

    public List<OptionDistribution> optionDistribution(UUID teacher, UUID quiz, Filter filter) {
        UUID version = select(teacher, quiz, filter);
        return scoped(CTE + """
                , answers as materialized (
                    select x.* from selected s join attempt_answers x on x.attempt_id = s.id where s.pct is not null
                ), totals as (
                    select question_id, count(*) presented, count(*) filter(where answered_at is null) blank
                    from answers group by question_id
                ), choices as (
                    select x.question_id, choice.id, count(*) selected
                    from answers x cross join lateral jsonb_array_elements_text(
                        case
                            when x.option_id is not null then jsonb_build_array(x.option_id)
                            when x.product_answer->>'optionId' is not null then jsonb_build_array(x.product_answer->>'optionId')
                            when jsonb_typeof(x.product_answer->'optionIds') = 'array' then x.product_answer->'optionIds'
                            else '[]'::jsonb
                        end
                    ) choice(id) group by x.question_id, choice.id
                ), counted as (
                    select question_id, jsonb_object_agg(id, selected) counts from choices group by question_id
                )
                select q.id, q.position, q.text, q.product_question, q.answer_scope,
                    coalesce(t.presented, 0) presented, coalesce(t.blank, 0) blank, coalesce(c.counts, '{}') counts,
                    coalesce((select jsonb_agg(jsonb_build_object('id', o.id, 'text', o.text) order by o.position)
                              from options o where o.question_id = q.id), '[]') legacy_options
                from questions q left join totals t on t.question_id = q.id left join counted c on c.question_id = q.id
                where q.quiz_version_id = :version order by q.position
                """, version, filter).query((rs, index) -> {
            UUID questionId = rs.getObject("id", UUID.class);
            var counts = json.readTree(rs.getString("counts"));
            var choices = new java.util.ArrayList<OptionCount>();
            String product = rs.getString("product_question");
            if (product == null) {
                for (var option : json.readTree(rs.getString("legacy_options"))) {
                    String id = option.path("id").asString();
                    choices.add(new OptionCount(UUID.fromString(id), option.path("text").asString(), counts.path(id).asLong()));
                }
            } else {
                var question = json.readValue(product, TypedQuestion.class);
                if (question.options() != null) {
                    var ids = TypedScoring.optionIds(question, rs.getObject("answer_scope", UUID.class));
                    for (int i = 0; i < ids.size(); i++) {
                        var id = ids.get(i);
                        choices.add(new OptionCount(id, question.options().get(i).text(), counts.path(id.toString()).asLong()));
                    }
                }
            }
            return new OptionDistribution(questionId, rs.getInt("position"), rs.getString("text"),
                    rs.getLong("presented"), rs.getLong("blank"), List.copyOf(choices));
        }).list();
    }

    public List<Row> rows(UUID teacher, UUID quiz, Filter filter) {
        UUID version = select(teacher, quiz, filter);
        return scoped(CTE + """
                select id, player_name, status::text, play_mode, coalesce(earned_points, score) points,
                    coalesce(max_points, total_questions), round(pct,2), duration_sec, started_at, finished_at
                from selected where pct is not null order by pct desc, finished_at, id limit 5001
                """, version, filter).query((rs, i) -> new Row(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                rs.getString(4), rs.getBigDecimal(5), rs.getInt(6), rs.getBigDecimal(7), rs.getObject(8, Integer.class),
                rs.getTimestamp(9).toInstant(), rs.getTimestamp(10).toInstant())).list();
    }

    private UUID select(UUID teacher, UUID quiz, Filter filter) {
        access.owned(teacher, quiz);
        if (filter.from() != null && filter.to() != null && !filter.from().isBefore(filter.to())) {
            throw new BusinessRuleException("Analytics start must precede its end");
        }
        if (filter.versionId() == null) {
            return versions.findByQuizIdAndStatus(quiz, VersionStatus.PUBLISHED).map(v -> v.getId()).orElse(null);
        }
        return versions.findByIdAndQuizId(filter.versionId(), quiz).map(v -> v.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Quiz version not found"));
    }

    private JdbcClient.StatementSpec scoped(String sql, UUID version, Filter f) {
        return jdbc.sql(sql).param("version", version, Types.OTHER).param("mode", f.mode() == null ? "" : f.mode().name())
                .param("classroom", f.classroomId(), Types.OTHER).param("assignment", f.assignmentId(), Types.OTHER)
                .param("from", offset(f.from()), Types.TIMESTAMP_WITH_TIMEZONE).param("to", offset(f.to()), Types.TIMESTAMP_WITH_TIMEZONE);
    }

    private static OffsetDateTime offset(Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }
}
