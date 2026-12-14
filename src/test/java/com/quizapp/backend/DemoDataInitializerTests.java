package com.quizapp.backend;

import com.quizapp.backend.demo.DemoDataInitializer;
import com.quizapp.backend.dtos.auth.request.LoginRequestDto;
import com.quizapp.backend.service.AuthService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

/** Runs the demo seed against its own database so its public quizzes and leaderboard entries cannot reach other tests. */
@SpringBootTest(properties = {"AI_PROVIDER=", "APP_DEMO_DATA_ENABLED=true", "APP_DEMO_DATA_PASSWORD=" + DemoDataInitializerTests.PASSWORD})
class DemoDataInitializerTests {
    static final String PASSWORD = "Demo-initializer-check-42";
    private static final PostgreSQLContainer DATABASE = startDatabase();

    @Autowired DemoDataInitializer initializer;
    @Autowired JdbcClient jdbc;
    @Autowired AuthService auth;

    private static PostgreSQLContainer startDatabase() {
        var database = new PostgreSQLContainer("postgres:15-alpine");
        database.start();
        return database;
    }

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", DATABASE::getJdbcUrl);
        registry.add("spring.datasource.username", DATABASE::getUsername);
        registry.add("spring.datasource.password", DATABASE::getPassword);
        registry.add("app.jwt.secret", () -> UUID.randomUUID().toString() + UUID.randomUUID());
    }

    private long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }

    @Test
    void seedsOneTeacherAndThreeStudentsWithContentToExplore() {
        assertThat(jdbc.sql("select role::text from users where email like '%@demo.test'").query(String.class).list())
                .containsExactlyInAnyOrder("TEACHER", "STUDENT", "STUDENT", "STUDENT");
        for (String email : List.of("aysel.mammadova@demo.test", "kamran.quliyev@demo.test", "nigar.hasanova@demo.test", "leyla.ismayilova@demo.test")) {
            assertThatCode(() -> auth.login(new LoginRequestDto(email, PASSWORD))).as(email).doesNotThrowAnyException();
        }

        assertSoftly(softly -> {
            softly.assertThat(count("select count(*) from quizzes")).isEqualTo(8);
            softly.assertThat(count("select count(*) from quiz_versions where status = 'PUBLISHED'")).isEqualTo(7);
            softly.assertThat(count("select count(*) from quiz_versions where status = 'DRAFT'")).isEqualTo(1);
            softly.assertThat(count("select count(*) from media_assets")).isEqualTo(1);
            softly.assertThat(count("select count(*) from bank_questions")).isEqualTo(4);

            // 3 students × 5 public quizzes, one retry, then a math and an essay assignment each.
            softly.assertThat(count("select count(*) from attempts where student_id is not null and status <> 'IN_PROGRESS'")).isEqualTo(22);
            softly.assertThat(count("select count(*) from attempts where student_id is not null and status = 'IN_PROGRESS'")).isEqualTo(1);
            softly.assertThat(count("select count(*) from attempts where student_id is null and status <> 'IN_PROGRESS'")).isEqualTo(3);
            softly.assertThat(count("""
                    select count(distinct (a.finished_at at time zone 'UTC')::date) from attempts a join users u on u.id = a.student_id
                    where u.email = 'kamran.quliyev@demo.test' and a.assignment_id is null and a.finished_at is not null""")).isGreaterThanOrEqualTo(5);

            softly.assertThat(count("select count(*) from classroom_members")).isEqualTo(3);
            softly.assertThat(count("select count(*) from assignments where status = 'PUBLISHED'")).isEqualTo(2);
            softly.assertThat(count("select count(*) from manual_grade_history")).isEqualTo(2);
            softly.assertThat(count("select count(*) from quiz_ratings")).isEqualTo(9);
            softly.assertThat(count("select count(*) from quiz_bookmarks")).isEqualTo(2);
            softly.assertThat(count("select count(*) from quiz_reports")).isEqualTo(1);
            softly.assertThat(jdbc.sql("select state from live_sessions order by state").query(String.class).list()).containsExactly("FINISHED", "LOBBY");
            softly.assertThat(count("select count(*) from ranked_credits")).isPositive();
        });
    }

    @Test
    void anotherStartLeavesExistingDemoDataAlone() {
        long users = count("select count(*) from users");
        long attempts = count("select count(*) from attempts");
        initializer.run(null);
        assertThat(count("select count(*) from users")).isEqualTo(users);
        assertThat(count("select count(*) from attempts")).isEqualTo(attempts);
    }
}
