package com.quizapp.backend.repository;

import com.quizapp.backend.dtos.product.LearnerDtos;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class LearnerRepository {
    private final JdbcClient jdbc;

    public void create(UUID student) {
        jdbc.sql("insert into student_profiles (user_id, alias) values (:user, :alias)")
                .param("user", student).param("alias", "Learner-" + student.toString().substring(0, 18)).update();
    }

    public LearnerDtos.Profile profile(UUID id, boolean lock) {
        return jdbc.sql("""
                select alias, leaderboard_opt_in, daily_goal_type, daily_goal_value
                from student_profiles where user_id = :user
                """ + (lock ? " for update" : ""))
                .param("user", id).query((rs, row) -> new LearnerDtos.Profile(rs.getString(1), rs.getBoolean(2),
                        LearnerDtos.Goal.valueOf(rs.getString(3)), rs.getInt(4))).optional().orElseThrow(
                        () -> new com.quizapp.backend.exception.ResourceNotFoundException("Student profile not found"));
    }

    public void update(UUID id, LearnerDtos.Profile input) {
        jdbc.sql("""
                update student_profiles set alias = :alias, leaderboard_opt_in = :consent,
                    daily_goal_type = :kind, daily_goal_value = :value where user_id = :user
                """).param("alias", input.alias()).param("consent", input.leaderboardOptIn())
                .param("kind", input.dailyGoalType().name()).param("value", input.dailyGoalValue()).param("user", id).update();
    }

    public void bookmark(UUID student, UUID quiz, boolean add) {
        jdbc.sql(add ? "insert into quiz_bookmarks (student_id, quiz_id) values (:student, :quiz) on conflict do nothing"
                        : "delete from quiz_bookmarks where student_id = :student and quiz_id = :quiz")
                .param("student", student).param("quiz", quiz).update();
    }

    public boolean mayRate(UUID student, UUID quiz) {
        return jdbc.sql("""
                select exists (select from attempts a join quiz_versions played on played.id = a.quiz_version_id
                    join quiz_versions current on current.quiz_id = played.quiz_id and current.status = 'PUBLISHED'
                    where a.student_id = :student and played.quiz_id = :quiz and a.assignment_id is null and a.grading_status is distinct from 'PENDING' and a.status in ('SUBMITTED','TIMED_OUT')
                    and current.product_settings ->> 'ratingsEnabled' = 'true')
                """).param("student", student).param("quiz", quiz).query(Boolean.class).single();
    }

    public void rate(UUID student, UUID quiz, int rating) {
        jdbc.sql("""
                insert into quiz_ratings (student_id, quiz_id, rating) values (:student, :quiz, :rating)
                on conflict (student_id, quiz_id) do update set rating = excluded.rating, updated_at = now()
                """).param("student", student).param("quiz", quiz).param("rating", rating).update();
    }
}
