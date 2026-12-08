package com.quizapp.backend;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.UUID;

public abstract class PostgresTestSupport {
    private static final PostgreSQLContainer DATABASE = startDatabase();
    private static final String TEST_SIGNING_KEY = UUID.randomUUID().toString() + UUID.randomUUID();

    private static PostgreSQLContainer startDatabase() {
        var database = new PostgreSQLContainer("postgres:15-alpine");
        database.start();
        return database;
    }

    protected static PostgreSQLContainer database() {
        return DATABASE;
    }

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", DATABASE::getJdbcUrl);
        registry.add("spring.datasource.username", DATABASE::getUsername);
        registry.add("spring.datasource.password", DATABASE::getPassword);
        registry.add("app.jwt.secret", () -> TEST_SIGNING_KEY);
        registry.add("app.auth.cookie-secure", () -> true);
        registry.add("app.cors.allowed-origins", () -> "http://localhost:5173");
    }
}
