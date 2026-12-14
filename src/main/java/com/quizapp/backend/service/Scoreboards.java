package com.quizapp.backend.service;

import com.quizapp.backend.entity.Attempt;
import com.quizapp.backend.entity.AttemptAnswer;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class Scoreboards {
    private static final String AGGREGATE = """
            with totals as (
                select p.user_id, p.alias, count(*) quizzes, sum(c.answered) answered, sum(c.correct) correct,
                       sum(100.000000000000000000 * c.earned_points / c.max_points) rank_points,
                       avg(100.000000000000000000 * c.earned_points / c.max_points) average,
                       coalesce(100.000000000000000000 * sum(c.correct) / nullif(sum(c.answered),0),0) accuracy,
                       max(c.finished_at) last_credit
                from ranked_credits c join student_profiles p on p.user_id = c.student_id
                join quizzes q on q.id = c.quiz_id
                where p.leaderboard_opt_in and not q.public_hidden and c.finished_at <= :asOf
                    and c.finished_at >= :periodStart
                group by p.user_id, p.alias
            )
            """;

    private final JdbcClient jdbc;
    private final Clock clock;

    public enum Metric {
        RANK_POINTS("rank_points desc, correct desc, quizzes desc, last_credit asc"),
        MOST_QUIZZES("quizzes desc, rank_points desc, last_credit asc"),
        MOST_ANSWERED("answered desc, correct desc, rank_points desc"),
        MOST_CORRECT("correct desc, accuracy desc, rank_points desc"),
        BEST_ACCURACY("accuracy desc, answered desc, rank_points desc"),
        BEST_AVERAGE("average desc, quizzes desc, rank_points desc");

        private final String order;

        Metric(String order) {
            this.order = order;
        }

        private String sample() {
            return switch (this) {
                case BEST_ACCURACY -> "where quizzes >= 3 and answered >= 20";
                case BEST_AVERAGE -> "where quizzes >= 3";
                default -> "";
            };
        }
    }

    public enum Period { ALL_TIME, LAST_7_DAYS, LAST_30_DAYS, THIS_MONTH }
    public enum Reason { OPTED_OUT, NO_CREDITS, INSUFFICIENT_SAMPLE }

    public record Rank(long rank, String alias, BigDecimal rankPoints, long quizzes, long answered, long correct,
                       BigDecimal accuracy, BigDecimal average) {}
    public record Board(Metric metric, Period period, Instant asOf, Instant periodStart, long total,
                        List<Rank> rows, int page, int size) {}
    public record Own(Rank row, Reason reason) {}

    public void credit(Attempt attempt, List<AttemptAnswer> answers) {
        UUID student = attempt.getStudentId();
        if (student == null || !attempt.isRankEligible() || attempt.getGradingStatus() != Attempt.GradingStatus.FINALIZED) {
            return;
        }
        UUID quiz = attempt.getQuizVersion().getQuiz().getId();
        jdbc.sql("""
                insert into ranked_credits
                    (student_id, quiz_id, attempt_id, earned_points, max_points, answered, correct, finished_at)
                values (:student, :quiz, :attempt, :points, :max, :answered, :correct, :finished)
                on conflict (student_id, quiz_id) do nothing
                """).param("student", student).param("quiz", quiz).param("attempt", attempt.getId())
                .param("points", attempt.getEarnedPoints()).param("max", attempt.getMaxPoints())
                .param("answered", answers.stream().filter(AttemptAnswer::answered).count()).param("correct", attempt.getScore())
                .param("finished", attempt.getFinishedAt().atOffset(ZoneOffset.UTC)).update();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Board board(Metric metric, Period period, int page, int size) {
        Scope scope = scope(period);
        long total = scoped(AGGREGATE + "select count(*) from totals " + metric.sample(), scope).query(Long.class).single();
        var rows = scoped(ranked(metric) + "select * from ranked order by rank_position limit :size offset :offset", scope)
                .param("size", size).param("offset", (long) page * size).query(this::rank).list();
        return new Board(metric, period, scope.asOf().toInstant(), period == Period.ALL_TIME ? null : scope.start().toInstant(),
                total, rows, page, size);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Own own(UUID student, Metric metric, Period period) {
        boolean optedIn = jdbc.sql("select leaderboard_opt_in from student_profiles where user_id = :id")
                .param("id", student).query(Boolean.class).optional().orElse(false);
        if (!optedIn) {
            return new Own(null, Reason.OPTED_OUT);
        }
        Scope scope = scope(period);
        var row = scoped(ranked(metric) + "select * from ranked where user_id = :student", scope)
                .param("student", student).query(this::rank).optional();
        if (row.isPresent()) {
            return new Own(row.get(), null);
        }
        boolean credited = scoped(AGGREGATE + "select exists(select from totals where user_id = :student)", scope)
                .param("student", student).query(Boolean.class).single();
        return new Own(null, credited ? Reason.INSUFFICIENT_SAMPLE : Reason.NO_CREDITS);
    }

    private static String ranked(Metric metric) {
        return AGGREGATE + ", ranked as (select *, row_number() over (order by " + metric.order
                + ", user_id asc) as rank_position from totals " + metric.sample() + ") ";
    }

    private Rank rank(ResultSet rs, int row) throws SQLException {
        return new Rank(rs.getLong("rank_position"), rs.getString("alias"), rs.getBigDecimal("rank_points"),
                rs.getLong("quizzes"), rs.getLong("answered"), rs.getLong("correct"),
                rs.getBigDecimal("accuracy"), rs.getBigDecimal("average"));
    }

    private JdbcClient.StatementSpec scoped(String sql, Scope scope) {
        return jdbc.sql(sql).param("asOf", scope.asOf()).param("periodStart", scope.start());
    }

    private Scope scope(Period period) {
        OffsetDateTime now = clock.instant().atOffset(ZoneOffset.UTC);
        OffsetDateTime start = switch (period) {
            case ALL_TIME -> Instant.EPOCH.atOffset(ZoneOffset.UTC);
            case LAST_7_DAYS -> now.minusDays(7);
            case LAST_30_DAYS -> now.minusDays(30);
            case THIS_MONTH -> now.toLocalDate().withDayOfMonth(1).atStartOfDay().atOffset(ZoneOffset.UTC);
        };
        return new Scope(now, start);
    }

    private record Scope(OffsetDateTime asOf, OffsetDateTime start) {}
}
