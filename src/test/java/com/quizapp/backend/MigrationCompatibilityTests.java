package com.quizapp.backend;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.sql.DriverManager;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class MigrationCompatibilityTests extends PostgresTestSupport {
    @ParameterizedTest
    @ValueSource(strings = {"5", "13"})
    void upgradesPopulatedHistoricalSchema(String from) throws Exception {
        String schema = "upgrade_" + from + "_" + UUID.randomUUID().toString().replace("-", "");
        var db = database();
        var configuration = Flyway.configure().dataSource(db.getJdbcUrl(), db.getUsername(), db.getPassword()).schemas(schema);
        configuration.target(from).load().migrate();

        try (var connection = DriverManager.getConnection(db.getJdbcUrl(), db.getUsername(), db.getPassword())) {
            connection.setSchema(schema);
            try (var sql = connection.createStatement()) {
                sql.executeUpdate("""
                        insert into users (id, name, email, password_hash)
                        values ('00000000-0000-0000-0000-000000000001', 'Migration fixture', 'upgrade@example.test', 'fixture')
                        """);
                sql.executeUpdate("""
                        insert into quizzes (id, owner_id, code, status)
                        values ('00000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000000001', 'UPGRADE1', 'PUBLISHED')
                        """);
                sql.executeUpdate("""
                        insert into quiz_versions (id, quiz_id, version_number, status, title, category, published_at)
                        values ('00000000-0000-0000-0000-000000000003', '00000000-0000-0000-0000-000000000002',
                            1, 'PUBLISHED', 'Upgrade fixture', 'Fixtures', now())
                        """);
                sql.executeUpdate("""
                        insert into attempts (id, quiz_version_id, player_name, access_token_hash, access_expires_at,
                                              status, score, total_questions, duration_sec, finished_at)
                        values ('00000000-0000-0000-0000-000000000004', '00000000-0000-0000-0000-000000000003',
                            'Legacy guest', repeat('a', 64), now() + interval '1 hour', 'SUBMITTED', 1, 1, 0, now())
                        """);
            }

            var upgraded = Flyway.configure().dataSource(db.getJdbcUrl(), db.getUsername(), db.getPassword())
                    .schemas(schema).load();
            upgraded.migrate();
            upgraded.validate();
            assertThat(upgraded.info().pending()).isEmpty();
            try (var sql = connection.createStatement();
                 var row = sql.executeQuery("""
                         select q.code, a.player_name, a.score, a.play_mode, u.suspended, u.auth_version
                         from attempts a join quiz_versions v on v.id = a.quiz_version_id join quizzes q on q.id = v.quiz_id
                         join users u on u.id = q.owner_id
                         """)) {
                assertThat(row.next()).isTrue();
                assertThat(row.getString("code")).isEqualTo("UPGRADE1");
                assertThat(row.getString("player_name")).isEqualTo("Legacy guest");
                assertThat(row.getInt("score")).isEqualTo(1);
                assertThat(row.getString("play_mode")).isEqualTo("ASSESSMENT");
                assertThat(row.getBoolean("suspended")).isFalse();
                assertThat(row.getLong("auth_version")).isZero();
                assertThat(row.next()).isFalse();
            }
        }
    }
}
