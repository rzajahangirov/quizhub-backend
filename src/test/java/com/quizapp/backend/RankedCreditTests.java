package com.quizapp.backend;

import com.quizapp.backend.dtos.auth.request.RegisterRequestDto;
import com.quizapp.backend.dtos.product.LearnerDtos;
import com.quizapp.backend.dtos.product.QuizPolicy;
import com.quizapp.backend.dtos.quiz.QuizDtos;
import com.quizapp.backend.repository.LearnerRepository;
import com.quizapp.backend.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class RankedCreditTests extends PostgresTestSupport {
    @Autowired AuthService auth;
    @Autowired LearnerRepository profiles;
    @Autowired QuizService quizzes;
    @Autowired QuizVersionService versions;
    @Autowired QuestionService questions;
    @Autowired PlayService play;
    @Autowired AttemptService attempts;
    @Autowired Scoreboards ranks;
    @Autowired Achievements achievements;
    @Autowired JdbcClient jdbc;

    @Test
    void concurrentFinalizationsCreditOnceAndRespectConsentAndModeration() throws Exception {
        UUID teacher = register("Instructor");
        UUID learner = register("Learner");
        jdbc.sql("update users set role = 'STUDENT' where id = :id").param("id", learner).update();
        profiles.create(learner);
        var profile = new LearnerDtos.Profile("Rank-" + learner.toString().substring(0, 12), true, LearnerDtos.Goal.QUIZZES, 1);
        profiles.update(learner, profile);
        var quiz = quizzes.create(teacher, new QuizDtos.CreateQuiz("Ranked", null, "Ranking"));
        var settings = new QuizDtos.PatchDraft();
        settings.setRevision(0);
        settings.setVisibility(QuizPolicy.Visibility.PUBLIC);
        settings.setRankedEnabled(true);
        settings.setReviewPolicy(QuizPolicy.Review.NEVER);
        int revision = quizzes.patch(teacher, quiz.id(), settings).revision();
        var options = List.of(new QuizDtos.OptionInput("A", true), new QuizDtos.OptionInput("B", false),
                new QuizDtos.OptionInput("C", false), new QuizDtos.OptionInput("D", false));
        for (int i = 0; i < 5; i++) {
            revision = questions.create(teacher, quiz.id(), new QuizDtos.QuestionInput("Question " + i, null, options, revision)).revision();
        }
        var publication = versions.publish(teacher, quiz.id(), revision);
        var first = play.startStudent(publication.code(), learner, null);
        var second = play.startStudent(publication.code(), learner, null);
        var guest = play.start(publication.code(), "Guest Reviewer");
        for (var started : List.of(first, second, guest)) {
            for (var q : started.questions()) {
                attempts.save(started.attemptId(), started.attemptId(), q.id(), q.options().getFirst().id());
            }
        }

        try (var pool = Executors.newFixedThreadPool(2)) {
            var go = new CountDownLatch(1);
            var a = pool.submit(() -> { go.await(); return attempts.submit(first.attemptId(), first.attemptId()); });
            var b = pool.submit(() -> { go.await(); return attempts.submit(second.attemptId(), second.attemptId()); });
            go.countDown();
            assertThat(a.get().score()).isEqualTo(5);
            assertThat(b.get().score()).isEqualTo(5);
        }
        attempts.submit(guest.attemptId(), guest.attemptId());
        for (var metric : List.of(Scoreboards.Metric.RANK_POINTS, Scoreboards.Metric.MOST_QUIZZES,
                Scoreboards.Metric.MOST_ANSWERED, Scoreboards.Metric.MOST_CORRECT)) {
            var mine = ranks.own(learner, metric, Scoreboards.Period.LAST_7_DAYS).row();
            assertThat(mine.quizzes()).isEqualTo(1);
            assertThat(mine.answered()).isEqualTo(5);
            assertThat(mine.rankPoints()).isEqualByComparingTo("100");
        }
        assertThat(ranks.own(learner, Scoreboards.Metric.BEST_ACCURACY, Scoreboards.Period.ALL_TIME).reason())
                .isEqualTo(Scoreboards.Reason.INSUFFICIENT_SAMPLE);
        assertThat(achievements.list(learner)).extracting(Achievements.Award::code).containsExactly("FIRST_QUIZ", "PERFECT_SCORE");
        assertThat(achievements.list(learner)).hasSize(2);
        profiles.update(learner, new LearnerDtos.Profile(profile.alias(), false, profile.dailyGoalType(), profile.dailyGoalValue()));
        assertThat(ranks.own(learner, Scoreboards.Metric.RANK_POINTS, Scoreboards.Period.ALL_TIME).reason())
                .isEqualTo(Scoreboards.Reason.OPTED_OUT);
        profiles.update(learner, profile);
        jdbc.sql("update quizzes set public_hidden = true where id = :id").param("id", quiz.id()).update();
        assertThat(ranks.own(learner, Scoreboards.Metric.RANK_POINTS, Scoreboards.Period.ALL_TIME).reason())
                .isEqualTo(Scoreboards.Reason.NO_CREDITS);
    }

    private UUID register(String name) {
        return auth.register(new RegisterRequestDto(name, UUID.randomUUID() + "@example.test", "Strong-fixture-password")).id();
    }
}
