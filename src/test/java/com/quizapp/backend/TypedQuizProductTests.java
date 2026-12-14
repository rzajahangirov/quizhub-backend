package com.quizapp.backend;

import com.quizapp.backend.dtos.auth.request.RegisterRequestDto;
import com.quizapp.backend.dtos.product.TypedQuestion;
import com.quizapp.backend.dtos.quiz.QuizDtos;
import com.quizapp.backend.exception.ConflictException;
import com.quizapp.backend.exception.ResourceNotFoundException;
import com.quizapp.backend.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class TypedQuizProductTests extends PostgresTestSupport {
    @Autowired AuthService auth;
    @Autowired QuizService quizzes;
    @Autowired QuizVersionService versions;
    @Autowired QuestionService questions;
    @Autowired QuestionBanks banks;
    @Autowired PlayService play;
    @Autowired AttemptService attempts;
    @Autowired ManualGradingService grades;
    @Autowired AnalyticsService analytics;

    @Test
    void weightsAndGradesAreDerivedFromVersionedContentAndBankCopiesStayIsolated() {
        UUID owner = teacher();
        UUID other = teacher();
        var bank = banks.create(owner, new QuestionBanks.Input("Numeric bank", null, null));
        var numeric = banks.add(owner, bank.id(), numeric("Ten", "10"));
        assertThat(banks.list(owner, "", 0, 10).getTotalElements()).isEqualTo(1);
        assertThat(banks.items(owner, bank.id(), "", "NUMERIC", 0, 10).getContent()).extracting(QuestionBanks.Item::id)
                .containsExactly(numeric.id());
        assertThatThrownBy(() -> banks.items(other, bank.id(), "", "", 0, 10)).isInstanceOf(ResourceNotFoundException.class);

        var quiz = quizzes.create(owner, new QuizDtos.CreateQuiz("Typed scoring", null, "Test"));
        var policy = new QuizDtos.PatchDraft();
        policy.setRevision(0);
        policy.setPassingPercent(new BigDecimal("55"));
        var draft = quizzes.patch(owner, quiz.id(), policy);
        var copy = questions.copyFromBank(owner, quiz.id(), new QuizDtos.OrderQuestions(List.of(numeric.id()), draft.revision()));
        assertThat(copy.questions().getFirst().typed().target()).isEqualByComparingTo("10");
        banks.edit(owner, bank.id(), numeric.id(), new QuestionBanks.Edit(0, numeric("Twenty", "20")));
        var essay = new TypedQuestion(TypedQuestion.Type.ESSAY, "Explain", 8, null, "Review explanation",
                null, null, null, null, null, null, null, "Well-reasoned answer", null, null);
        var inserted = questions.create(owner, quiz.id(), QuizDtos.QuestionInput.from(essay, copy.revision()));
        var published = versions.publish(owner, quiz.id(), inserted.revision());

        var start = play.start(published.code(), "Guest Tester");
        var id = start.attemptId();
        var items = start.questions();
        var first = items.getFirst();
        var last = items.getLast();
        attempts.flag(id, id, first.id(), true);
        assertThat(attempts.progress(id, id).questions().getFirst().flagged()).isTrue();
        attempts.save(id, id, first.id(), answer(TypedQuestion.Type.NUMERIC, null, new BigDecimal("10.50")));
        attempts.save(id, id, last.id(), answer(TypedQuestion.Type.ESSAY, "My explanation", null));
        var pending = attempts.submit(id, id);
        assertThat(pending.earnedPoints()).isNull();
        assertThat(pending.pendingManualCount()).isEqualTo(1);
        assertThat(pending.review()).isNull();
        assertThat(analytics.stats(owner, quiz.id(), published.versionId()).summary().completedAttempts()).isZero();

        var item = grades.list(owner, "PENDING", 0, 10).getContent().getFirst();
        assertThat(item.answer()).isEqualTo("My explanation");
        var grade = new ManualGradingService.GradeInput(0, new BigDecimal("1.50"), "Sound reasoning", null);
        assertThatThrownBy(() -> grades.apply(other, item.id(), grade)).isInstanceOf(ResourceNotFoundException.class);
        grades.apply(owner, item.id(), grade);
        assertThatThrownBy(() -> grades.apply(owner, item.id(), grade)).isInstanceOf(ConflictException.class);
        var result = attempts.result(id, id);
        assertThat(result.earnedPoints()).isEqualByComparingTo("5.50");
        assertThat(result.percent()).isEqualByComparingTo("45.83");
        assertThat(result.maxPoints()).isEqualTo(12);
        assertThat(result.passed()).isFalse();
        assertThat(result.partialCount()).isEqualTo(1);
        assertThat(result.review().getLast().feedback()).isEqualTo("Sound reasoning");
        grades.apply(owner, item.id(), new ManualGradingService.GradeInput(1, new BigDecimal("3.00"), null, "Rubric correction"));
        assertThat(attempts.result(id, id).passed()).isTrue();
    }

    @Test
    void practiceFeedbackLocksTheAnswerAndSurvivesReconnect() {
        UUID owner = teacher();
        var quiz = quizzes.create(owner, new QuizDtos.CreateQuiz("Locked practice", null, "Test"));
        var policy = new QuizDtos.PatchDraft();
        policy.setRevision(0);
        policy.setMode(com.quizapp.backend.dtos.product.QuizPolicy.Mode.PRACTICE);
        policy.setPracticeFeedback(true);
        int revision = quizzes.patch(owner, quiz.id(), policy).revision();
        var added = questions.create(owner, quiz.id(), QuizDtos.QuestionInput.from(numeric("Measure", "10"), revision));
        var published = versions.publish(owner, quiz.id(), added.revision());
        var started = play.start(published.code(), "Practice Guest");
        var id = started.attemptId();
        UUID q = started.questions().getFirst().id();
        var correct = answer(TypedQuestion.Type.NUMERIC, null, new BigDecimal("10"));
        assertThat(started.questions().getFirst().feedback()).isNull();
        assertThat(attempts.save(id, id, q, correct).feedback().correct()).isTrue();
        assertThat(attempts.progress(id, id).questions().getFirst().feedback().correct()).isTrue();
        assertThat(attempts.save(id, id, q, correct).feedback().correct()).isTrue();
        assertThatThrownBy(() -> attempts.save(id, id, q, answer(TypedQuestion.Type.NUMERIC, null, BigDecimal.ZERO)))
                .isInstanceOf(ConflictException.class);
        assertThat(attempts.submit(id, id).percent()).isEqualByComparingTo("100");
    }

    private UUID teacher() {
        return auth.register(new RegisterRequestDto("Instructor", UUID.randomUUID() + "@example.test", "Strong-fixture-password")).id();
    }

    private static TypedQuestion numeric(String prompt, String value) {
        return new TypedQuestion(TypedQuestion.Type.NUMERIC, prompt, 4, null, null, null, null, null,
                new BigDecimal(value), new BigDecimal("0.50"), "cm", null, null, null, null);
    }

    private static TypedQuestion.Answer answer(TypedQuestion.Type type, String text, BigDecimal number) {
        return new TypedQuestion.Answer(type, null, null, text, number, null);
    }
}
