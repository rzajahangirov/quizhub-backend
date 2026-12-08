package com.quizapp.backend;

import com.quizapp.backend.dtos.auth.request.RegisterRequestDto;
import com.quizapp.backend.dtos.quiz.QuizDtos;
import com.quizapp.backend.security.JwtService;
import com.quizapp.backend.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class QuizAnalyticsTests extends PostgresTestSupport {
    @Autowired MockMvc mvc;
    @Autowired AuthService auth;
    @Autowired JwtService jwt;
    @Autowired QuizService quizzes;
    @Autowired QuizVersionService versions;
    @Autowired QuestionService questions;
    @Autowired PlayService play;
    @Autowired AttemptService attempts;
    @Autowired AnalyticsService analytics;

    @Test
    void computesVersionStatisticsRanksCompletedAttemptsAndProtectsCsv() throws Exception {
        var owner = teacher();
        UUID quiz = quizzes.create(owner, new QuizDtos.CreateQuiz("Analytics", null, "QA")).id();
        var patch = new QuizDtos.PatchDraft();
        patch.setRevision(0);
        patch.setShowLeaderboard(true);
        int revision = quizzes.patch(owner, quiz, patch).revision();
        var content = new ArrayList<QuizDtos.QuestionView>();
        for (int index = 1; index <= 10; index++) {
            var added = questions.create(owner, quiz, question("Question " + index, revision));
            content.add(added.question());
            revision = added.revision();
        }
        var published = versions.publish(owner, quiz, revision);
        UUID sixth = finish(published.code(), "=2+2", content, 6);
        finish(published.code(), "Best", content, 9);
        finish(published.code(), "Third", content, 7);
        play.start(published.code(), "Incomplete");

        var page = analytics.results(owner, quiz, published.versionId(), 0, 2, "score");
        assertThat(page.page().getContent()).extracting(row -> row.score()).containsExactly(9, 7);
        assertThat(page.summary().completedAttempts()).isEqualTo(3);
        assertThat(page.summary().bestScore()).isEqualTo(9);
        assertThat(page.summary().averagePercent()).isEqualByComparingTo("73.3");
        var stats = analytics.stats(owner, quiz, null);
        assertThat(stats.distribution().from50Below80()).isEqualTo(2);
        assertThat(stats.distribution().atLeast80()).isEqualTo(1);
        assertThat(stats.hardest().getFirst().position()).isEqualTo(10);

        String base = "/api/v1/quizzes/" + quiz;
        mvc.perform(get(base + "/results.csv").header(HttpHeaders.AUTHORIZATION, bearer(teacher())).accept("text/csv"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mvc.perform(get(base + "/results.csv").header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk()).andExpect(content().string(containsString(sixth + ",\"'=2+2\"")));

        mvc.perform(get("/api/v1/play/" + published.code() + "/leaderboard"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].playerName").value("Best"))
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[0].attemptId").doesNotExist());

        versions.archive(owner, quiz);
        mvc.perform(get("/api/v1/play/" + published.code() + "/leaderboard")).andExpect(status().isNotFound());
        assertThat(analytics.stats(owner, quiz, published.versionId()).summary().completedAttempts()).isEqualTo(3);
    }

    @Test
    void hidesDisabledLeaderboardAndReturnsAnEmptySummary() throws Exception {
        UUID owner = teacher();
        UUID quiz = quizzes.create(owner, new QuizDtos.CreateQuiz("Hidden", null, "QA")).id();
        var added = questions.create(owner, quiz, question("Question", 0));
        var published = versions.publish(owner, quiz, added.revision());
        var stats = analytics.stats(owner, quiz, null);
        assertThat(stats.summary().completedAttempts()).isZero();
        assertThat(stats.summary().bestScore()).isNull();
        assertThat(stats.summary().averagePercent()).isNull();
        assertThat(stats.hardest()).isEmpty();
        mvc.perform(get("/api/v1/play/" + published.code() + "/leaderboard")).andExpect(status().isNotFound());
    }

    private UUID finish(String code, String playerName, List<QuizDtos.QuestionView> content, int score) {
        UUID attempt = play.start(code, playerName).attemptId();
        for (int index = 0; index < content.size(); index++) {
            var question = content.get(index);
            attempts.save(attempt, attempt, question.id(), question.options().get(index < score ? 0 : 1).id());
        }
        attempts.submit(attempt, attempt);
        return attempt;
    }

    private UUID teacher() {
        return auth.register(new RegisterRequestDto("Teacher", UUID.randomUUID() + "@example.test",
                "A-strong-test-password")).id();
    }

    private String bearer(UUID teacher) {
        return "Bearer " + jwt.issue(teacher);
    }

    private static QuizDtos.QuestionInput question(String text, int revision) {
        return new QuizDtos.QuestionInput(text, null, List.of(new QuizDtos.OptionInput("A", true),
                new QuizDtos.OptionInput("B", false), new QuizDtos.OptionInput("C", false),
                new QuizDtos.OptionInput("D", false)), revision);
    }
}
