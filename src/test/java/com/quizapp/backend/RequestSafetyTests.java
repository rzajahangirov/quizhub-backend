package com.quizapp.backend;

import com.quizapp.backend.dtos.auth.request.LoginRequestDto;
import com.quizapp.backend.dtos.auth.request.RegisterRequestDto;
import com.quizapp.backend.exception.InvalidCredentialsException;
import com.quizapp.backend.security.OpaqueTokens;
import com.quizapp.backend.service.AuthService;
import com.quizapp.backend.service.RefreshTokenService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class RequestSafetyTests extends PostgresTestSupport {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired AuthService auth;
    @Autowired RefreshTokenService refresh;
    @Autowired OpaqueTokens tokens;
    @Autowired JdbcTemplate jdbc;

    @Test
    void returnsRetryAfterAndCorrelationIdAfterFiveLoginAttempts() throws Exception {
        for (int request = 0; request < 5; request++) {
            mvc.perform(post("/api/v1/auth/login").with(requestContext -> {
                        requestContext.setRemoteAddr("192.0.2.101");
                        return requestContext;
                    }).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"missing@example.test\",\"password\":\"wrong-password\"}"))
                    .andExpect(status().isUnauthorized());
        }
        var response = mvc.perform(post("/api/v1/auth/login").with(requestContext -> {
                    requestContext.setRemoteAddr("192.0.2.101");
                    return requestContext;
                }).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"missing@example.test\",\"password\":\"wrong-password\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.code").value("RATE_LIMITED")).andReturn().getResponse();
        assertThat(json.readTree(response.getContentAsString()).path("traceId").asString())
                .isEqualTo(response.getHeader("X-Request-Id"));
    }

    @Test
    void deletesExpiredRefreshRecordsWithoutRemovingValidSessions() {
        String email = UUID.randomUUID() + "@example.test";
        String password = "A-strong-test-password";
        auth.register(new RegisterRequestDto("Teacher", email, password));
        var expired = auth.login(new LoginRequestDto(email, password));
        var valid = auth.login(new LoginRequestDto(email, password));
        String hash = tokens.hash(expired.cookieToken());
        jdbc.update("""
                update refresh_tokens set created_at = now() - interval '2 days',
                                          expires_at = now() - interval '1 day'
                where token_hash = ?
                """, hash);
        refresh.removeExpired();
        assertThat(jdbc.queryForObject("select count(*) from refresh_tokens where token_hash = ?", Long.class, hash))
                .isZero();
        assertThatThrownBy(() -> auth.refresh(expired.cookieToken())).isInstanceOf(InvalidCredentialsException.class);
        assertThat(auth.refresh(valid.cookieToken()).response().accessToken()).isNotBlank();
    }
}
