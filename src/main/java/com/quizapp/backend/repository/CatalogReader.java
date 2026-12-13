package com.quizapp.backend.repository;

import com.quizapp.backend.dtos.product.LearnerDtos.CatalogQuiz;
import com.quizapp.backend.dtos.product.LearnerDtos.Sort;
import com.quizapp.backend.dtos.product.QuizPolicy;
import com.quizapp.backend.payloads.PaginationPayload;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class CatalogReader {
    private static final String FROM = """
            from quizzes q join quiz_versions v on v.quiz_id = q.id
            """;
    private static final String VISIBLE = """
            q.status = 'PUBLISHED' and v.status = 'PUBLISHED' and not q.public_hidden
            and v.product_settings ->> 'visibility' = 'PUBLIC'
            and (v.product_settings ->> 'availableFrom' is null or (v.product_settings ->> 'availableFrom')::timestamptz <= now())
            and (v.product_settings ->> 'availableUntil' is null or (v.product_settings ->> 'availableUntil')::timestamptz > now())
            """;
    private static final String SELECT = """
            select q.id, q.code, v.title, v.category, v.description, v.time_limit_sec, v.published_at,
                   v.product_settings ->> 'difficulty' difficulty, v.product_settings ->> 'language' language,
                   v.product_settings ->> 'mode' mode, (v.product_settings ->> 'rankedEnabled')::boolean ranked,
                   array(select jsonb_array_elements_text(coalesce(v.product_settings -> 'tags', '[]'))) tags,
                   (select count(*) from questions x where x.quiz_version_id = v.id) question_count,
                   (select round(avg(r.rating), 2) from quiz_ratings r where r.quiz_id = q.id) rating,
                   (select count(*) from quiz_ratings r where r.quiz_id = q.id) rating_count,
                   (select count(*) from attempts a where a.quiz_version_id = v.id and a.status in ('SUBMITTED','TIMED_OUT') and a.assignment_id is null and a.grading_status is distinct from 'PENDING') completed
            """;

    private final JdbcClient jdbc;

    public PaginationPayload<CatalogQuiz> list(Filter filter, int page, int size) {
        String where = """
                 where (
                    :pattern = '' or lower(v.title) like :pattern escape '!' or lower(coalesce(v.description, '')) like :pattern escape '!'
                    or lower((v.product_settings -> 'tags')::text) like :pattern escape '!'
                 ) and (:category = '' or v.category = :category)
                   and (:difficulty = '' or v.product_settings ->> 'difficulty' = :difficulty)
                   and (:language = '' or v.product_settings ->> 'language' = :language)
                   and (:mode = '' or v.product_settings ->> 'mode' = :mode)
                   and (:tag = '' or jsonb_exists(v.product_settings -> 'tags', :tag))
                   and case :duration
                       when 'SHORT' then v.time_limit_sec <= 300
                       when 'MEDIUM' then v.time_limit_sec between 301 and 900
                       when 'LONG' then v.time_limit_sec > 900
                       when 'UNTIMED' then v.time_limit_sec is null
                       else true end
                   and (:questionType = '' or exists (
                       select from questions x where x.quiz_version_id = v.id
                       and coalesce(x.product_question ->> 'type', 'SINGLE_CHOICE') = :questionType
                   ))
                   and
                """ + VISIBLE;
        long total = filters(jdbc.sql("select count(*) " + FROM + where), filter).query(Long.class).single();
        String order = switch (filter.sort()) {
            case title -> "lower(v.title), q.id";
            case popular -> "completed desc, v.published_at desc, q.id";
            case rating -> "case when rating_count >= 3 then 0 else 1 end, rating desc nulls last, rating_count desc, q.id";
            case newest -> "v.published_at desc, q.id";
        };
        // A derived table makes projected aggregates available to ordering expressions.
        var content = filters(jdbc.sql("select * from (" + SELECT + FROM + where + ") result "
                        + "order by " + (filter.sort() == Sort.rating ? order.replace("q.id", "id") :
                        order.replace("v.", "").replace("q.", ""))
                        + " limit :size offset :offset"), filter)
                .param("size", size).param("offset", (long) page * size).query(CatalogReader::map).list();
        return pagination(content, page, size, total);
    }

    public Optional<CatalogQuiz> visible(UUID quizId) {
        return jdbc.sql(SELECT + FROM + " where q.id = :quiz and " + VISIBLE)
                .param("quiz", quizId).query(CatalogReader::map).optional();
    }

    public List<String> categories() {
        return jdbc.sql("select distinct v.category " + FROM + " where " + VISIBLE + " order by v.category limit 100")
                .query(String.class).list();
    }

    public PaginationPayload<CatalogQuiz> bookmarks(UUID student, int page, int size) {
        String scope = FROM + " join quiz_bookmarks b on b.quiz_id = q.id where b.student_id = :student and " + VISIBLE;
        var items = jdbc.sql(SELECT + scope + " order by b.created_at desc, q.id limit :size offset :offset")
                .param("student", student).param("size", size).param("offset", (long) page * size).query(CatalogReader::map).list();
        long total = jdbc.sql("select count(*) " + scope).param("student", student).query(Long.class).single();
        return pagination(items, page, size, total);
    }

    public List<CatalogQuiz> recommended(UUID student) {
        return jdbc.sql(SELECT + FROM + " where " + VISIBLE + """
                  and not exists (select 1 from attempts a join quiz_versions old on old.id = a.quiz_version_id
                                  where a.student_id = :student and old.quiz_id = q.id)
                  order by v.published_at desc, q.id limit 3
                """).param("student", student).query(CatalogReader::map).list();
    }

    public static <T> PaginationPayload<T> pagination(List<T> items, int page, int size, long total) {
        int totalPages = Math.toIntExact((total + size - 1) / size);
        return new PaginationPayload<>(items, page, size, total, totalPages, page + 1 >= totalPages);
    }

    private static JdbcClient.StatementSpec filters(JdbcClient.StatementSpec stmt, Filter filter) {
        String pattern = filter.q().strip().toLowerCase(Locale.ROOT);
        return stmt.param("pattern", pattern.isEmpty() ? "" : "%" + pattern.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%")
                .param("category", filter.category()).param("difficulty", filter.difficulty()).param("language", filter.language())
                .param("mode", filter.mode()).param("tag", filter.tag().toLowerCase(Locale.ROOT))
                .param("duration", filter.duration() == null ? "" : filter.duration().name())
                .param("questionType", filter.questionType());
    }

    private static CatalogQuiz map(ResultSet rs, int ignored) throws SQLException {
        return new CatalogQuiz(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("title"),
                rs.getString("category"), rs.getString("description"), QuizPolicy.Difficulty.valueOf(rs.getString("difficulty")),
                rs.getString("language"), QuizPolicy.Mode.valueOf(rs.getString("mode")), rs.getInt("question_count"),
                rs.getObject("time_limit_sec", Integer.class), rs.getBoolean("ranked"),
                rs.getTimestamp("published_at").toInstant(), List.of((String[]) rs.getArray("tags").getArray()),
                rs.getBigDecimal("rating"), rs.getLong("rating_count"), rs.getLong("completed"));
    }

    public enum Duration { SHORT, MEDIUM, LONG, UNTIMED }

    public record Filter(String q, String category, String difficulty, String language, String mode, String tag,
                         Sort sort, Duration duration, String questionType) {}
}
