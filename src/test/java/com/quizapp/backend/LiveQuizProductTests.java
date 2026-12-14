package com.quizapp.backend;

import com.quizapp.backend.dtos.auth.request.RegisterRequestDto;
import com.quizapp.backend.dtos.product.TypedQuestion;
import com.quizapp.backend.dtos.quiz.QuizDtos;
import com.quizapp.backend.exception.ConflictException;
import com.quizapp.backend.exception.InvalidCredentialsException;
import com.quizapp.backend.exception.ResourceNotFoundException;
import com.quizapp.backend.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class LiveQuizProductTests extends PostgresTestSupport {
    @Autowired AuthService auth;
    @Autowired QuizService quizzes;
    @Autowired QuizVersionService versions;
    @Autowired QuestionService questions;
    @Autowired LiveSessions live;
    @Autowired JdbcClient jdbc;

    @Test
    void twoParticipantsReconnectAndOnlyHostCanRevealAndFinish() throws Exception {
        var owner = teacher();
        var another = teacher();
        var quiz = quizzes.create(owner, new QuizDtos.CreateQuiz("Live Test", null, "Science"));
        var choices = List.of(new QuizDtos.OptionInput("A", true), new QuizDtos.OptionInput("B", false),
                new QuizDtos.OptionInput("C", false), new QuizDtos.OptionInput("D", false));
        questions.create(owner, quiz.id(), new QuizDtos.QuestionInput("First", null, choices, 0));
        questions.create(owner, quiz.id(), new QuizDtos.QuestionInput("Second", null, choices, 1));
        var published = versions.publish(owner, quiz.id(), 2);
        var created = live.create(owner, new LiveSessions.Create(published.versionId(), 120, 2, true));
        var id = created.id();
        assertThatThrownBy(() -> live.host(another, id)).isInstanceOf(ResourceNotFoundException.class);
        var alice = live.join(created.pin(), new LiveSessions.Join("Alice"), null);
        var bob = live.join(created.pin(), new LiveSessions.Join("Bob"), null);
        assertThatThrownBy(() -> live.join(created.pin(), new LiveSessions.Join("Third"), null)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> live.participant(id, created.pin(), false)).isInstanceOf(InvalidCredentialsException.class);
        var lobby = live.host(owner, id);
        var first = live.command(owner, id, LiveSessions.Action.START, null, lobby.sequence());
        var visible = live.participant(id, alice.participantToken(), false);
        assertThat(visible.roster()).isNull();
        assertThat(visible.correctOptionIds()).isNull();
        assertThat(visible.question().options()).hasSize(4);
        var correct = answer(visible.question().options().getFirst().id());
        var incorrect = answer(visible.question().options().getLast().id());
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> live.answer(id, first.roundId(), alice.participantToken(), correct));
            var b = pool.submit(() -> live.answer(id, first.roundId(), bob.participantToken(), incorrect));
            a.get();
            b.get();
        }
        live.answer(id, first.roundId(), alice.participantToken(), correct);
        assertThatThrownBy(() -> live.answer(id, first.roundId(), alice.participantToken(), incorrect)).isInstanceOf(ConflictException.class);
        assertThat(live.participant(id, alice.participantToken(), false).answered()).isTrue();
        var host = live.host(owner, id);
        assertThat(host.answerCount()).isEqualTo(2);
        var closed = live.command(owner, id, LiveSessions.Action.CLOSE, first.roundId(), host.sequence());
        var revealed = live.command(owner, id, LiveSessions.Action.REVEAL, first.roundId(), closed.sequence());
        assertThat(revealed.correctOptionIds()).containsExactly(correct.optionId());
        var second = live.command(owner, id, LiveSessions.Action.NEXT, null, revealed.sequence());
        jdbc.sql("update live_rounds set deadline = now() - interval '1 second' where id = :id").param("id", second.roundId()).update();
        var late = answer(second.question().options().getFirst().id());
        assertThatThrownBy(() -> live.answer(id, second.roundId(), bob.participantToken(), late)).isInstanceOf(ConflictException.class);
        var expired = live.host(owner, id);
        assertThat(expired.state()).isEqualTo(LiveSessions.State.QUESTION_CLOSED);
        var last = live.command(owner, id, LiveSessions.Action.REVEAL, second.roundId(), expired.sequence());
        live.command(owner, id, LiveSessions.Action.FINISH, null, last.sequence());
        var result = live.participant(id, alice.participantToken(), true);
        assertThat(result.state()).isEqualTo(LiveSessions.State.FINISHED);
        assertThat(result.ownPoints()).isEqualTo(1);
        assertThat(result.podium()).extracting(LiveSessions.Standing::displayName).containsExactly("Alice", "Bob");
    }

    private UUID teacher() {
        return auth.register(new RegisterRequestDto("Teacher", UUID.randomUUID() + "@example.test", "Strong-fixture-password")).id();
    }

    private static TypedQuestion.Answer answer(UUID option) {
        return new TypedQuestion.Answer(TypedQuestion.Type.SINGLE_CHOICE, option, null, null, null, null);
    }
}
