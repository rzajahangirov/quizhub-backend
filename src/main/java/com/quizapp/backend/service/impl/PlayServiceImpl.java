package com.quizapp.backend.service.impl;

import com.quizapp.backend.dtos.attempt.AttemptDtos;
import com.quizapp.backend.dtos.quiz.QuizDtos;
import com.quizapp.backend.entity.Attempt;
import com.quizapp.backend.entity.AttemptAnswer;
import com.quizapp.backend.entity.QuizVersion;
import com.quizapp.backend.enums.QuizStatus;
import com.quizapp.backend.enums.VersionStatus;
import com.quizapp.backend.exception.ConflictException;
import com.quizapp.backend.exception.ResourceNotFoundException;
import com.quizapp.backend.repository.AttemptAnswerRepository;
import com.quizapp.backend.repository.AttemptRepository;
import com.quizapp.backend.repository.QuestionRepository;
import com.quizapp.backend.repository.QuizRepository;
import com.quizapp.backend.repository.QuizVersionRepository;
import com.quizapp.backend.security.OpaqueTokens;
import com.quizapp.backend.service.AttemptViews;
import com.quizapp.backend.service.PlayService;
import com.quizapp.backend.service.QuizCodes;
import com.quizapp.backend.service.QuizViews;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class PlayServiceImpl implements PlayService {
    private final QuizRepository quizzes;
    private final QuizVersionRepository versions;
    private final QuestionRepository questions;
    private final AttemptRepository attempts;
    private final AttemptAnswerRepository answers;
    private final QuizViews quizViews;
    private final AttemptViews attemptViews;
    private final OpaqueTokens tokens;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    @Override
    @Transactional(readOnly = true)
    public AttemptDtos.Preview preview(String code) {
        var quiz = quizzes.findByCodeAndStatus(QuizCodes.normalize(code), QuizStatus.PUBLISHED)
                .orElseThrow(PlayServiceImpl::quizNotFound);
        var version = published(quiz.getId());
        return new AttemptDtos.Preview(version.getTitle(), version.getDescription(), version.getCategory(),
                questions.countByQuizVersionId(version.getId()), version.getTimeLimitSec(),
                version.isShowLeaderboard(), version.isShowAnswerReview());
    }

    @Override
    @Transactional
    public AttemptDtos.Started start(String code, String playerName) {
        var quiz = quizzes.lockByCodeAndStatus(QuizCodes.normalize(code), QuizStatus.PUBLISHED)
                .orElseThrow(PlayServiceImpl::quizNotFound);
        QuizVersion version = published(quiz.getId());
        List<QuizDtos.QuestionView> source = new ArrayList<>(quizViews.questions(version.getId()));
        if (source.isEmpty()) {
            throw new ConflictException("Published quiz has no questions");
        }
        if (version.isShuffleQuestions()) {
            Collections.shuffle(source, random);
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        String token = tokens.generate();
        Attempt attempt = storeAttempt(version, playerName, source.size(), now, tokens.hash(token));
        List<AttemptAnswer> snapshots = snapshot(attempt, source);
        answers.saveAll(snapshots);
        return new AttemptDtos.Started(attempt.getId(), token, now, attempt.getExpiresAt(),
                AttemptViews.quiz(version, source.size()), attemptViews.questions(source, snapshots));
    }

    private Attempt storeAttempt(QuizVersion version, String playerName, int total, Instant now, String hash) {
        var attempt = new Attempt();
        attempt.setQuizVersion(version);
        attempt.setPlayerName(playerName);
        attempt.setAccessTokenHash(hash);
        attempt.setAccessExpiresAt(now.plus(Duration.ofDays(7)));
        attempt.setStartedAt(now);
        if (version.getTimeLimitSec() != null) {
            attempt.setExpiresAt(now.plusSeconds(version.getTimeLimitSec()));
        }
        attempt.setTotalQuestions(total);
        return attempts.save(attempt);
    }

    private List<AttemptAnswer> snapshot(Attempt attempt, List<QuizDtos.QuestionView> questions) {
        var snapshots = new ArrayList<AttemptAnswer>(questions.size());
        int position = 1;
        for (var question : questions) {
            var order = new ArrayList<>(question.options().stream().map(QuizDtos.OptionView::id).toList());
            if (order.size() != 4) {
                throw new ConflictException("Published question has invalid options");
            }
            if (attempt.getQuizVersion().isShuffleOptions()) {
                Collections.shuffle(order, random);
            }
            var answer = new AttemptAnswer();
            answer.setAttemptId(attempt.getId());
            answer.setQuizVersionId(attempt.getQuizVersion().getId());
            answer.setQuestionId(question.id());
            answer.setQuestionPosition(position++);
            answer.setOptionOrder(order);
            snapshots.add(answer);
        }
        return snapshots;
    }

    private QuizVersion published(UUID id) {
        return versions.findByQuizIdAndStatus(id, VersionStatus.PUBLISHED).orElseThrow(PlayServiceImpl::quizNotFound);
    }

    private static ResourceNotFoundException quizNotFound() {
        return new ResourceNotFoundException("Quiz not found");
    }
}
