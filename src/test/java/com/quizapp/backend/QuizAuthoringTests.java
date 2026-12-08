package com.quizapp.backend;

import com.quizapp.backend.dtos.auth.request.RegisterRequestDto;
import com.quizapp.backend.security.JwtService;
import com.quizapp.backend.service.AuthService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class QuizAuthoringTests extends PostgresTestSupport {
    private static final String QUIZZES = "/api/v1/quizzes";
    private static final String OPTIONS = """
            [{"text":"A","correct":true},{"text":"B","correct":false},
             {"text":"C","correct":false},{"text":"D","correct":false}]
            """;

    @Autowired MockMvc mvc;
    @Autowired AuthService auth;
    @Autowired JwtService jwt;
    @Autowired ObjectMapper json;

    @Test
    void listsOnlyOwnQuizzesAndMasksOwnershipForReadsAndWrites() throws Exception {
        String owner = teacher();
        String outsider = teacher();
        String quiz = create(owner, "Java Fundamentals");
        create(outsider, "Other Quiz");

        mvc.perform(get(QUIZZES).header(HttpHeaders.AUTHORIZATION, owner).param("q", "java"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].id").value(quiz));
        mvc.perform(get(QUIZZES + "/" + quiz).header(HttpHeaders.AUTHORIZATION, outsider))
                .andExpect(status().isNotFound());
        mvc.perform(delete(QUIZZES + "/" + quiz).header(HttpHeaders.AUTHORIZATION, outsider))
                .andExpect(status().isNotFound());
    }

    @Test
    void validatesQuestionsAndReordersPositionsAtomically() throws Exception {
        String owner = teacher();
        String quiz = create(owner, "Atomic draft");
        String draft = QUIZZES + "/" + quiz + "/draft";

        mvc.perform(post(draft + "/questions").header(HttpHeaders.AUTHORIZATION, owner)
                        .contentType(MediaType.APPLICATION_JSON).content(question("Invalid", 0, "[]")))
                .andExpect(status().isUnprocessableContent());
        String first = add(owner, draft, "First", 0);
        mvc.perform(post(draft + "/questions").header(HttpHeaders.AUTHORIZATION, owner)
                        .contentType(MediaType.APPLICATION_JSON).content(question("Stale", 0, OPTIONS)))
                .andExpect(status().isConflict());
        String second = add(owner, draft, "Second", 1);
        mvc.perform(put(draft + "/question-order").header(HttpHeaders.AUTHORIZATION, owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"revision\":2,\"questionIds\":[\"%s\",\"%s\"]}".formatted(second, first)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.revision").value(3))
                .andExpect(jsonPath("$.data.questions[0].id").value(second))
                .andExpect(jsonPath("$.data.questions[0].position").value(1));
        mvc.perform(delete(draft + "/questions/" + second).header(HttpHeaders.AUTHORIZATION, owner)
                        .header(HttpHeaders.IF_MATCH, "\"3\""))
                .andExpect(status().isNoContent());
        mvc.perform(patch(draft).header(HttpHeaders.AUTHORIZATION, owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"revision\":4,\"timeLimitSec\":60}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.timeLimitSec").value(60))
                .andExpect(jsonPath("$.data.questions[0].position").value(1));
        mvc.perform(patch(draft).header(HttpHeaders.AUTHORIZATION, owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"revision\":5,\"timeLimitSec\":null}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.timeLimitSec").doesNotExist());
        mvc.perform(delete(QUIZZES + "/" + quiz).header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isNoContent());
    }

    private String create(String bearer, String title) throws Exception {
        MvcResult result = mvc.perform(post(QUIZZES).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"%s\",\"category\":\"Training\"}".formatted(title)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.draft.revision").value(0))
                .andReturn();
        return json.readTree(result.getResponse().getContentAsString()).at("/data/id").asString();
    }

    private String add(String bearer, String draft, String text, int revision) throws Exception {
        MvcResult result = mvc.perform(post(draft + "/questions").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON).content(question(text, revision, OPTIONS)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.revision").value(revision + 1)).andReturn();
        return json.readTree(result.getResponse().getContentAsString()).at("/data/question/id").asString();
    }

    private static String question(String text, int revision, String options) {
        return "{\"text\":\"%s\",\"revision\":%s,\"options\":%s}".formatted(text, revision, options);
    }

    private String teacher() {
        var account = auth.register(new RegisterRequestDto("Teacher", UUID.randomUUID() + "@example.test",
                "A-strong-test-password"));
        return "Bearer " + jwt.issue(account.id());
    }
}
