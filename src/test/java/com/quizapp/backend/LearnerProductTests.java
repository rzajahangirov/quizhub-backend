package com.quizapp.backend;

import com.quizapp.backend.dtos.auth.request.RegisterRequestDto;
import com.quizapp.backend.dtos.product.QuizPolicy;
import com.quizapp.backend.dtos.quiz.QuizDtos;
import com.quizapp.backend.service.AuthService;
import com.quizapp.backend.service.QuestionService;
import com.quizapp.backend.service.QuizService;
import com.quizapp.backend.service.QuizVersionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class LearnerProductTests extends PostgresTestSupport {
    private static final String API = "/api/v1";
    private static final String STUDENT = API + "/students/me";
    @Autowired MockMvc mvc;
    @Autowired com.quizapp.backend.service.LearnerService learners;
    @Autowired com.quizapp.backend.security.JwtService jwt;
    @Autowired ObjectMapper json;
    @Autowired AuthService auth;
    @Autowired QuizService quizzes;
    @Autowired QuestionService questions;
    @Autowired QuizVersionService versions;

    @Test
    void publicOptInAndLearnerCapabilitiesKeepPrivateAttemptsIsolated() throws Exception {
        String learner = registerStudent();
        String other = registerStudent();
        var owner = auth.register(new RegisterRequestDto("Instructor", UUID.randomUUID() + "@example.test",
                "Fixture-password-test")).id();
        var unlisted = create(owner, "Unlisted fixture", false);
        var published = create(owner, "Public fixture", true);
        mvc.perform(get(API + "/discover/quizzes").param("q", "fixture"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].code").value(published.code()));
        mvc.perform(get(API + "/discover/quizzes").param("q", "Public fixture")
                        .param("duration", "UNTIMED").param("questionType", "SINGLE_CHOICE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(1));
        mvc.perform(get(API + "/discover/quizzes").param("q", "Public fixture")
                        .param("duration", "SHORT").param("questionType", "ESSAY"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(0));
        mvc.perform(get(API + "/discover/quizzes/" + unlisted.id())).andExpect(status().isNotFound());
        mvc.perform(get(API + "/quizzes").header("Authorization", learner)).andExpect(status().isForbidden());
        mvc.perform(get(STUDENT + "/profile").header("Authorization", learner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.leaderboardOptIn").value(false));
        mvc.perform(put(STUDENT + "/bookmarks/" + published.id()).header("Authorization", learner)).andExpect(status().isNoContent());
        mvc.perform(put(STUDENT + "/bookmarks/" + published.id()).header("Authorization", learner)).andExpect(status().isNoContent());
        mvc.perform(get(STUDENT + "/bookmarks").header("Authorization", learner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1));
        mvc.perform(get(STUDENT + "/bookmarks").header("Authorization", other)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));

        String startPath = STUDENT + "/play/" + published.code() + "/start";
        JsonNode begun = payload(mvc.perform(post(startPath).header("Authorization", learner))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        String id = begun.path("attemptId").asString();
        String capability = "Bearer " + begun.path("attemptToken").asString();
        String attempt = API + "/attempts/" + id;
        mvc.perform(post(STUDENT + "/attempts/" + id + "/resume").header("Authorization", other))
                .andExpect(status().isNotFound());
        JsonNode resumed = payload(mvc.perform(post(STUDENT + "/attempts/" + id + "/resume").header("Authorization", learner))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        mvc.perform(get(attempt).header("Authorization", capability)).andExpect(status().isUnauthorized());
        String replacement = "Bearer " + resumed.path("attemptToken").asString();
        assertThat(replacement).isNotEqualTo(capability);
        String q = begun.at("/questions/0/id").asString();
        String choice = begun.at("/questions/0/options/0/id").asString();
        mvc.perform(put(attempt + "/answers/" + q).header("Authorization", replacement)
                .contentType(MediaType.APPLICATION_JSON).content("{\"optionId\":\""+choice+"\"}")).andExpect(status().isOk());
        mvc.perform(post(attempt + "/submit").header("Authorization", replacement)).andExpect(status().isOk());
        assertThat(learners.dashboard(jwt.identity(learner.substring(7)).id()).progress().completed()).isEqualTo(1);
        mvc.perform(get(STUDENT + "/dashboard").header("Authorization", learner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.progress.completed").value(1));
        mvc.perform(get(STUDENT + "/records").header("Authorization", learner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].attemptId").value(id))
                .andExpect(jsonPath("$.data.content[0].versionNumber").value(1));
        mvc.perform(get(STUDENT + "/records").header("Authorization", other)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));
        mvc.perform(get(STUDENT + "/attempts/" + id + "/result").header("Authorization", other)).andExpect(status().isNotFound());
        mvc.perform(post(startPath).header("Authorization", learner)).andExpect(status().isConflict());
        mvc.perform(put(API + "/discover/quizzes/" + published.id() + "/rating").header("Authorization", learner)
                .contentType(MediaType.APPLICATION_JSON).content("{\"rating\":5}")).andExpect(status().isOk());
        versions.archive(owner, published.id());
        mvc.perform(get(API + "/discover/quizzes/" + published.id())).andExpect(status().isNotFound());
    }

    private Published create(UUID owner, String title, boolean visible) {
        var draft = quizzes.create(owner, new QuizDtos.CreateQuiz(title, null, "Product test"));
        int revision = 0;
        if (visible) {
            var settings = new QuizDtos.PatchDraft();
            settings.setRevision(revision);
            settings.setVisibility(QuizPolicy.Visibility.PUBLIC);
            settings.setRatingsEnabled(true);
            settings.setAttemptLimit(1);
            revision = quizzes.patch(owner, draft.id(), settings).revision();
        }
        var change = questions.create(owner, draft.id(), new QuizDtos.QuestionInput("Sample question", "Explanation",
                List.of(new QuizDtos.OptionInput("A", true), new QuizDtos.OptionInput("B", false),
                        new QuizDtos.OptionInput("C", false), new QuizDtos.OptionInput("D", false)), revision));
        return new Published(draft.id(), versions.publish(owner, draft.id(), change.revision()).code());
    }

    private String registerStudent() throws Exception {
        String email = UUID.randomUUID() + "@example.test";
        String input = "{\"email\":\""+email+"\",\"password\":\"Fixture-password-test\"";
        mvc.perform(post(API + "/auth/register/student").contentType(MediaType.APPLICATION_JSON)
                        .content(input + ",\"name\":\"Learner\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.role").value("STUDENT"));
        return "Bearer " + payload(mvc.perform(post(API + "/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(input + "}").with(request -> { request.setRemoteAddr(UUID.randomUUID().toString()); return request; }))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("accessToken").asString();
    }

    private JsonNode payload(String body) {
        return json.readTree(body).path("data");
    }

    private record Published(UUID id, String code) {}
}
