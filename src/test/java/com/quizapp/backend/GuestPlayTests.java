package com.quizapp.backend;

import com.quizapp.backend.dtos.auth.request.RegisterRequestDto;
import com.quizapp.backend.dtos.quiz.QuizDtos;
import com.quizapp.backend.repository.AttemptRepository;
import com.quizapp.backend.security.JwtService;
import com.quizapp.backend.security.OpaqueTokens;
import com.quizapp.backend.service.AuthService;
import com.quizapp.backend.service.QuestionService;
import com.quizapp.backend.service.QuizService;
import com.quizapp.backend.service.QuizVersionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class GuestPlayTests extends PostgresTestSupport {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired AuthService auth;
    @Autowired JwtService jwt;
    @Autowired QuizService quizzes;
    @Autowired QuestionService questions;
    @Autowired QuizVersionService versions;
    @Autowired AttemptRepository attempts;
    @Autowired OpaqueTokens tokens;

    @Test
    void guestResumeKeepsTheOrderAndSelectionWithoutExposingCorrectAnswers() throws Exception {
        UUID teacher = teacher();
        var quiz = quizzes.create(teacher, new QuizDtos.CreateQuiz("Guest quiz", null, "QA"));
        var settings = new QuizDtos.PatchDraft();
        settings.setRevision(0);
        settings.setShuffleQuestions(true);
        settings.setShuffleOptions(true);
        quizzes.patch(teacher, quiz.id(), settings);
        questions.create(teacher, quiz.id(), question("First", 1));
        questions.create(teacher, quiz.id(), question("Second", 2));
        String code = versions.publish(teacher, quiz.id(), 3).code();
        mvc.perform(get(play(code.toLowerCase(Locale.ROOT))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.questionCount").value(2))
                .andExpect(jsonPath("$.data.questions").doesNotExist());

        JsonNode start = start(code);
        String id = start.at("/attemptId").asString();
        String raw = start.at("/attemptToken").asString();
        String expectedHash = attempts.findById(UUID.fromString(id)).orElseThrow().getAccessTokenHash();
        assertThat(expectedHash).isEqualTo(tokens.hash(raw)).isNotEqualTo(raw);

        String path = "/api/v1/attempts/" + id;
        var first = start.at("/questions/0");
        String question = first.at("/id").asString();
        String option = first.at("/options/0/id").asString();
        String foreign = start.at("/questions/1/options/0/id").asString();

        mvc.perform(put(path + "/answers/" + question).header(HttpHeaders.AUTHORIZATION, bearer(raw))
                        .contentType(MediaType.APPLICATION_JSON).content(option(foreign)))
                .andExpect(status().isUnprocessableContent());
        for (int repetition = 0; repetition < 2; repetition++) {
            mvc.perform(put(path + "/answers/" + question).header(HttpHeaders.AUTHORIZATION, bearer(raw))
                            .contentType(MediaType.APPLICATION_JSON).content(option(option)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.answeredCount").value(1));
        }

        String progress = mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, bearer(raw)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.answeredCount").value(1))
                .andExpect(jsonPath("$.data.questions[0].selectedOptionId").value(option))
                .andExpect(jsonPath("$.data.questions[0].options[0].correct").doesNotExist())
                .andExpect(jsonPath("$.data.questions[0].explanation").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(progress).at("/data/questions/0/options")).isEqualTo(first.at("/options"));

        mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, bearer(start(code).at("/attemptToken").asString())))
                .andExpect(status().isNotFound());
        mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, bearer(jwt.issue(teacher))))
                .andExpect(status().isForbidden());

        versions.archive(teacher, quiz.id());
        mvc.perform(post(play(code) + "/start").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"playerName\":\"Guest\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, bearer(raw))).andExpect(status().isOk());
    }

    private JsonNode start(String code) throws Exception {
        var body = mvc.perform(post(play(code) + "/start").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"playerName\":\"Guest\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).path("data");
    }

    private UUID teacher() {
        return auth.register(new RegisterRequestDto("Teacher", UUID.randomUUID() + "@example.test",
                "A-strong-test-password")).id();
    }

    private static String play(String code) {
        return "/api/v1/play/" + code;
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    private static String option(String id) {
        return "{\"optionId\":\"%s\"}".formatted(id);
    }

    private static QuizDtos.QuestionInput question(String text, int revision) {
        return new QuizDtos.QuestionInput(text, "Secret explanation", List.of(new QuizDtos.OptionInput("A", true),
                new QuizDtos.OptionInput("B", false), new QuizDtos.OptionInput("C", false),
                new QuizDtos.OptionInput("D", false)), revision);
    }
}
