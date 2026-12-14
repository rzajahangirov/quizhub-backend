package com.quizapp.backend.service.impl;

import com.quizapp.backend.dtos.attempt.AttemptDtos;
import com.quizapp.backend.dtos.quiz.QuizDtos;
import com.quizapp.backend.dtos.product.LearnerDtos;
import com.quizapp.backend.dtos.product.QuizPolicy;
import com.quizapp.backend.entity.Attempt;
import com.quizapp.backend.entity.AttemptAnswer;
import com.quizapp.backend.entity.QuizVersion;
import com.quizapp.backend.enums.QuizStatus;
import com.quizapp.backend.enums.VersionStatus;
import com.quizapp.backend.exception.ConflictException;
import com.quizapp.backend.exception.ResourceNotFoundException;
import com.quizapp.backend.repository.AttemptAnswerRepository;
import com.quizapp.backend.repository.AttemptRepository;
import com.quizapp.backend.repository.LearnerRepository;
import com.quizapp.backend.repository.QuestionRepository;
import com.quizapp.backend.repository.QuizRepository;
import com.quizapp.backend.repository.QuizVersionRepository;
import com.quizapp.backend.security.OpaqueTokens;
import com.quizapp.backend.service.AttemptViews;
import com.quizapp.backend.service.PlayService;
import com.quizapp.backend.service.ProductQuizRules;
import com.quizapp.backend.service.QuizCodes;
import com.quizapp.backend.service.QuizViews;
import com.quizapp.backend.service.TypedScoring;
import com.quizapp.backend.dtos.product.TypedQuestion;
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
    private final ProductQuizRules productRules;
    private final LearnerRepository learners;
    private final SecureRandom random = new SecureRandom();

    @Override
    @Transactional(readOnly = true)
    public AttemptDtos.Preview preview(String code) {
        var quiz = quizzes.findByCodeAndStatus(QuizCodes.normalize(code), QuizStatus.PUBLISHED)
                .orElseThrow(PlayServiceImpl::quizNotFound);
        var version = published(quiz.getId());
        productRules.requireJoin(version, clock.instant(), null, false);
        return new AttemptDtos.Preview(version.getTitle(), version.getDescription(), version.getCategory(),
                questions.countByQuizVersionId(version.getId()), version.getTimeLimitSec(),
                version.isShowLeaderboard(), version.isShowAnswerReview(), version.getAccessPasswordHash() != null,
                QuizPolicy.of(version).integrityEnabled());
    }

    @Override
    @Transactional
    public AttemptDtos.Started start(String code, String playerName) {
        return start(code, playerName, null, null, false);
    }

    @Override
    @Transactional
    public AttemptDtos.Started start(String code, String playerName, String accessPassword) {
        return start(code, playerName, accessPassword, null, false);
    }

    @Override
    @Transactional
    public AttemptDtos.Started startStudent(String code, UUID studentId, String accessPassword) {
        LearnerDtos.Profile profile = learners.profile(studentId, true);
        return start(code, profile.alias(), accessPassword, studentId, profile.leaderboardOptIn());
    }

    private AttemptDtos.Started start(String code, String playerName, String accessPassword, UUID studentId, boolean optedIn) {
        var quiz = quizzes.lockByCodeAndStatus(QuizCodes.normalize(code), QuizStatus.PUBLISHED)
                .orElseThrow(PlayServiceImpl::quizNotFound);
        QuizVersion version = published(quiz.getId());
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        productRules.requireJoin(version, now, accessPassword, true);
        var policy = QuizPolicy.of(version);
        if (studentId != null && policy.mode() == QuizPolicy.Mode.ASSESSMENT && policy.attemptLimit() != null
                && attempts.countByStudentIdAndQuizVersionQuizIdAndPlayModeAndAssignmentIdIsNull(studentId, quiz.getId(), policy.mode()) >= policy.attemptLimit()) {
            throw new ConflictException("The student has reached the attempt limit");
        }
        boolean eligible = studentId != null && optedIn && policy.rankedEnabled()
                && policy.visibility() == QuizPolicy.Visibility.PUBLIC && !quiz.isPublicHidden();
        return createAttempt(version, playerName, studentId, eligible, null, null, now);
    }

    @Override
    @Transactional
    public AttemptDtos.Started startAssigned(QuizVersion version, UUID studentId, UUID assignmentId, Instant cutoff) {
        var profile = learners.profile(studentId, false);
        return createAttempt(version, profile.alias(), studentId, false, assignmentId, cutoff,
                clock.instant().truncatedTo(ChronoUnit.MICROS));
    }

    private AttemptDtos.Started createAttempt(QuizVersion version, String playerName, UUID studentId, boolean eligible,
                                               UUID assignmentId, Instant cutoff, Instant now) {
        var policy = QuizPolicy.of(version);
        List<QuizDtos.QuestionView> source = new ArrayList<>(quizViews.questions(version.getId()));
        if (source.isEmpty()) {
            throw new ConflictException("Published quiz has no questions");
        }
        if (version.isShuffleQuestions() || policy.poolSize() != null) {
            Collections.shuffle(source, random);
        }

        if (policy.poolSize() != null && policy.poolSize() < source.size()) {
            source = source.subList(0, policy.poolSize());
            if (!version.isShuffleQuestions()) {
                source.sort(java.util.Comparator.comparingInt(QuizDtos.QuestionView::position));
            }
        }
        String token = tokens.generate();
        Attempt attempt = storeAttempt(version, playerName, source.size(), now, tokens.hash(token), studentId, eligible,
                assignmentId, cutoff);
        attempt.setMaxPoints(source.stream().mapToInt(question -> question.typed() == null ? 1 : question.typed().points()).sum());
        List<AttemptAnswer> snapshots = snapshot(attempt, source);
        answers.saveAll(snapshots);
        return new AttemptDtos.Started(attempt.getId(), token, now, attempt.getExpiresAt(),
                AttemptViews.quiz(version, source.size(), assignmentId != null), attemptViews.questions(source, snapshots, false));
    }

    private Attempt storeAttempt(QuizVersion version, String playerName, int total, Instant now, String hash,
                                 UUID studentId, boolean eligible, UUID assignmentId, Instant cutoff) {
        var policy = QuizPolicy.of(version);
        var attempt = new Attempt();
        attempt.setQuizVersion(version);
        attempt.setPlayerName(playerName);
        attempt.setAccessTokenHash(hash);
        attempt.setAccessExpiresAt(now.plus(Duration.ofDays(7)));
        attempt.setStartedAt(now);
        attempt.setStudentId(studentId);
        attempt.setAssignmentId(assignmentId);
        attempt.setPlayMode(assignmentId == null ? policy.mode() : QuizPolicy.Mode.ASSESSMENT);
        attempt.setRankEligible(eligible);
        if (version.getTimeLimitSec() != null) {
            attempt.setExpiresAt(now.plusSeconds(version.getTimeLimitSec()));
        }
        Instant hardClose = assignmentId != null ? cutoff : policy.closePolicy() == QuizPolicy.Close.HARD ? policy.closes() : null;
        if (hardClose != null && (attempt.getExpiresAt() == null || attempt.getExpiresAt().isAfter(hardClose))) {
            attempt.setExpiresAt(hardClose);
        }
        attempt.setTotalQuestions(total);
        return attempts.save(attempt);
    }

    private List<AttemptAnswer> snapshot(Attempt attempt, List<QuizDtos.QuestionView> questions) {
        var snapshots = new ArrayList<AttemptAnswer>(questions.size());
        int position = 1;
        for (var question : questions) {
            var typed = question.typed();
            var order = new ArrayList<>(typed == null ? question.options().stream().map(QuizDtos.OptionView::id).toList()
                    : TypedScoring.optionIds(typed, question.answerScope()));
            if (typed == null && order.size() != 4) {
                throw new ConflictException("Published question has invalid options");
            }
            if (attempt.getQuizVersion().isShuffleOptions() || typed != null && typed.type() == TypedQuestion.Type.MATCHING) {
                Collections.shuffle(order, random);
            }
            var answer = new AttemptAnswer();
            answer.setAttemptId(attempt.getId());
            answer.setQuizVersionId(attempt.getQuizVersion().getId());
            answer.setQuestionId(question.id());
            answer.setQuestionPosition(position++);
            answer.setOptionOrder(order);
            answer.setTypedQuestion(typed != null);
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
