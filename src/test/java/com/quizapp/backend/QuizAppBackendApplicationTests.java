package com.quizapp.backend;

import com.quizapp.backend.repository.TeacherRepository;
import com.quizapp.backend.security.RefreshCookies;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class QuizAppBackendApplicationTests extends PostgresTestSupport {
    private static final String AUTH = "/api/v1/auth";
    private static final String ORIGIN = "http://localhost:5173";
    private static final String PASSWORD = "A-strong-test-password";

    @Autowired MockMvc mvc;
    @Autowired TeacherRepository teachers;
    @Autowired PasswordEncoder passwords;
    @Autowired tools.jackson.databind.ObjectMapper json;

    @Test
    void normalizesEmailHashesPasswordAndRejectsDuplicates() throws Exception {
        String email = uniqueEmail();
        mvc.perform(post(AUTH + "/register").contentType(MediaType.APPLICATION_JSON)
                        .content(registration(" " + email.toUpperCase(java.util.Locale.ROOT) + " ", PASSWORD)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.email").value(email))
                .andExpect(jsonPath("$.data.role").value("TEACHER"))
                .andExpect(jsonPath("$.data.passwordHash").doesNotExist());

        assertThat(passwords.matches(PASSWORD, teachers.findByEmail(email).orElseThrow().getPasswordHash())).isTrue();
        mvc.perform(post(AUTH + "/register").contentType(MediaType.APPLICATION_JSON).content(registration(email, PASSWORD)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONFLICT"));
        mvc.perform(post(AUTH + "/login").contentType(MediaType.APPLICATION_JSON).content(login(email, "incorrect")))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void rotatesCookieAndRevokesFamilyWhenOldCookieIsReused() throws Exception {
        String email = uniqueEmail();
        mvc.perform(post(AUTH + "/register").contentType(MediaType.APPLICATION_JSON).content(registration(email, PASSWORD)))
                .andExpect(status().isCreated());
        MvcResult login = mvc.perform(post(AUTH + "/login").contentType(MediaType.APPLICATION_JSON)
                        .content(login(email, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("HttpOnly")))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("Secure")))
                .andExpect(jsonPath("$.data.expiresIn").value(900))
                .andReturn();

        String access = json.readTree(login.getResponse().getContentAsString()).at("/data/accessToken").asString();
        mvc.perform(get(AUTH + "/me")).andExpect(status().isUnauthorized());
        mvc.perform(get(AUTH + "/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + access))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.email").value(email));

        Cookie original = refreshCookie(login);
        mvc.perform(post(AUTH + "/refresh").cookie(original)).andExpect(status().isForbidden());
        MvcResult rotated = mvc.perform(post(AUTH + "/refresh").header(HttpHeaders.ORIGIN, ORIGIN).cookie(original))
                .andExpect(status().isOk()).andReturn();
        Cookie successor = refreshCookie(rotated);
        assertThat(successor.getValue()).isNotEqualTo(original.getValue());
        mvc.perform(post(AUTH + "/refresh").header(HttpHeaders.ORIGIN, ORIGIN).cookie(original))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(AUTH + "/refresh").header(HttpHeaders.ORIGIN, ORIGIN).cookie(successor))
                .andExpect(status().isUnauthorized());
    }

    private static Cookie refreshCookie(MvcResult result) {
        String setCookie = result.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        return new Cookie(RefreshCookies.NAME, setCookie.substring(setCookie.indexOf('=') + 1, setCookie.indexOf(';')));
    }

    private static String uniqueEmail() {
        return UUID.randomUUID() + "@example.test";
    }

    private static String registration(String email, String password) {
        return "{\"name\":\"Teacher\",\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password);
    }

    private static String login(String email, String password) {
        return "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password);
    }
}
