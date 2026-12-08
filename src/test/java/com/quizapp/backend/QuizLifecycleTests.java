package com.quizapp.backend;

import com.quizapp.backend.dtos.auth.request.RegisterRequestDto;
import com.quizapp.backend.dtos.quiz.QuizDtos;
import com.quizapp.backend.enums.QuizStatus;
import com.quizapp.backend.enums.VersionStatus;
import com.quizapp.backend.exception.BusinessRuleException;
import com.quizapp.backend.exception.ConflictException;
import com.quizapp.backend.exception.ResourceNotFoundException;
import com.quizapp.backend.repository.QuestionRepository;
import com.quizapp.backend.service.AuthService;
import com.quizapp.backend.service.QuestionService;
import com.quizapp.backend.service.QuizService;
import com.quizapp.backend.service.QuizVersionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@AutoConfigureMockMvc
class QuizLifecycleTests extends PostgresTestSupport {
    @Autowired AuthService auth;
    @Autowired QuizService quizzes;
    @Autowired QuestionService questions;
    @Autowired QuizVersionService versions;
    @Autowired QuestionRepository storedQuestions;

    @Test
    void publishesNewVersionsWithoutMutatingEarlierQuestionsOrChangingCode() {
        UUID owner = teacher();
        UUID quiz = quizzes.create(owner, new QuizDtos.CreateQuiz("Versions", null, "QA")).id();

        assertThatThrownBy(() -> versions.publish(owner, quiz, 0)).isInstanceOf(BusinessRuleException.class);
        UUID originalQuestion = questions.create(owner, quiz, question("Original", 0)).question().id();
        var first = versions.publish(owner, quiz, 1);
        assertThat(first.code()).matches("[A-Z0-9]{8}");
        assertThat(first.joinPath()).isEqualTo("/play/" + first.code());
        assertThatThrownBy(() -> quizzes.delete(owner, quiz)).isInstanceOf(ConflictException.class);

        var draft = versions.draft(owner, quiz);
        UUID copiedQuestion = draft.questions().getFirst().id();
        assertThat(copiedQuestion).isNotEqualTo(originalQuestion);
        assertThatThrownBy(() -> versions.draft(owner, quiz)).isInstanceOf(ConflictException.class);
        questions.update(owner, quiz, copiedQuestion, question("New version", 0));
        var second = versions.publish(owner, quiz, 1);

        assertThat(second.code()).isEqualTo(first.code());
        assertThat(second.versionNumber()).isEqualTo(2);
        assertThat(versions.history(owner, quiz)).extracting(QuizDtos.VersionSummary::status)
                .containsExactly(VersionStatus.PUBLISHED, VersionStatus.SUPERSEDED);
        assertThat(storedQuestions.findById(originalQuestion).orElseThrow().getText()).isEqualTo("Original");
        assertThat(storedQuestions.findById(copiedQuestion).orElseThrow().getText()).isEqualTo("New version");

        var copied = versions.copy(owner, quiz, first.versionId());
        assertThat(copied.id()).isNotEqualTo(quiz);
        assertThat(copied.code()).isNull();
        assertThat(copied.status()).isEqualTo(QuizStatus.DRAFT);
        assertThat(copied.draft().questions().getFirst().id()).isNotEqualTo(originalQuestion);
        assertThat(copied.draft().questions().getFirst().text()).isEqualTo("Original");
    }

    @Test
    void archiveIsIdempotentAndRetainsThePublishedSnapshot() {
        UUID owner = teacher();
        UUID quiz = quizzes.create(owner, new QuizDtos.CreateQuiz("Archive", null, "QA")).id();
        questions.create(owner, quiz, question("Question", 0));
        var published = versions.publish(owner, quiz, 1);
        var archived = versions.archive(owner, quiz);
        assertThat(archived.status()).isEqualTo(QuizStatus.ARCHIVED);
        assertThat(archived.published().id()).isEqualTo(published.versionId());
        assertThat(versions.archive(owner, quiz).archivedAt()).isEqualTo(archived.archivedAt());
        assertThatThrownBy(() -> versions.draft(owner, quiz)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> versions.history(teacher(), quiz)).isInstanceOf(ResourceNotFoundException.class);
    }

    private UUID teacher() {
        return auth.register(new RegisterRequestDto("Teacher", UUID.randomUUID() + "@example.test",
                "A-strong-test-password")).id();
    }

    private static QuizDtos.QuestionInput question(String text, int revision) {
        return new QuizDtos.QuestionInput(text, "Explanation", List.of(new QuizDtos.OptionInput("A", true),
                new QuizDtos.OptionInput("B", false), new QuizDtos.OptionInput("C", false),
                new QuizDtos.OptionInput("D", false)), revision);
    }
}
