package com.quizapp.backend.service.impl;

import com.quizapp.backend.dtos.attempt.AttemptDtos;
import com.quizapp.backend.dtos.product.LearnerDtos;
import com.quizapp.backend.dtos.product.QuizPolicy;
import com.quizapp.backend.service.IntegrityEvents;
import com.quizapp.backend.dtos.product.TypedQuestion;
import com.quizapp.backend.entity.AttemptAnswer;
import com.quizapp.backend.service.TypedScoring;
import com.quizapp.backend.entity.Attempt;
import com.quizapp.backend.enums.AttemptStatus;
import com.quizapp.backend.exception.BusinessRuleException;
import com.quizapp.backend.exception.ConflictException;
import com.quizapp.backend.exception.InvalidCredentialsException;
import com.quizapp.backend.exception.ResourceNotFoundException;
import com.quizapp.backend.repository.AttemptAnswerRepository;
import com.quizapp.backend.repository.AttemptRepository;
import com.quizapp.backend.service.AttemptFinalizer;
import com.quizapp.backend.service.AttemptService;
import com.quizapp.backend.service.AttemptViews;
import com.quizapp.backend.security.OpaqueTokens;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AttemptServiceImpl implements AttemptService {
    private static final int EXPIRY_BATCH = 100;

    private final AttemptRepository attempts;
    private final AttemptAnswerRepository answers;
    private final AttemptViews views;
    private final AttemptFinalizer finalizer;
    private final IntegrityEvents integrity;
    private final Clock clock;
    private final OpaqueTokens tokens;

    @Override
    @Transactional
    public AttemptDtos.Progress progress(UUID identity, UUID attemptId) {
        var locked = checkedAttempt(identity, attemptId);
        Attempt attempt = locked.attempt();
        Instant now = locked.now();
        var stored = answers.findByAttemptIdOrderByQuestionPositionAsc(attemptId);
        int saved = (int) stored.stream().filter(AttemptAnswer::answered).count();
        return new AttemptDtos.Progress(attemptId, attempt.getStatus(), now, attempt.getExpiresAt(),
                AttemptViews.quiz(attempt.getQuizVersion(), attempt.getTotalQuestions(), attempt.getAssignmentId() != null), saved,
                attempt.getTotalQuestions(), views.questions(attempt.getQuizVersion().getId(), stored, AttemptViews.practiceFeedback(attempt)));
    }

    @Override
    @Transactional(noRollbackFor = ConflictException.class)
    public AttemptDtos.Saved save(UUID identity, UUID attemptId, UUID questionId, UUID optionId) {
        return save(identity, attemptId, questionId, new TypedQuestion.Answer(null, optionId, null, null, null, null));
    }

    @Override
    @Transactional(noRollbackFor = ConflictException.class)
    public AttemptDtos.Saved save(UUID identity, UUID attemptId, UUID questionId, TypedQuestion.Answer input) {
        var locked = checkedAttempt(identity, attemptId);
        Attempt attempt = locked.attempt();
        Instant now = locked.now();
        if (attempt.getStatus() != AttemptStatus.IN_PROGRESS) {
            throw new ConflictException("The attempt no longer accepts answers");
        }

        var answer = answers.findByAttemptIdAndQuestionId(attemptId, questionId)
                .orElseThrow(() -> new ResourceNotFoundException("Attempt question not found"));
        boolean feedback = AttemptViews.practiceFeedback(attempt);
        boolean firstAnswer = answer.getAnsweredAt() == null;
        if (answer.isTypedQuestion()) {
            var value = TypedScoring.validateAnswer(answer.getQuestion().getTyped(), answer.getQuestion().getAnswerScope(), input);
            if (!value.equals(answer.getProductAnswer())) {
                requireEditable(answer, feedback);
                answer.setProductAnswer(value);
                answer.setAnsweredAt(now);
            }
        } else {
            UUID optionId = input.optionId();
            if (optionId == null || !answer.getOptionOrder().contains(optionId) || input.optionIds() != null
                    || input.text() != null || input.value() != null || input.pairs() != null
                    || input.type() != null && input.type() != TypedQuestion.Type.SINGLE_CHOICE) {
                throw new BusinessRuleException("Option does not belong to the question");
            }
            if (!optionId.equals(answer.getOptionId())) {
                requireEditable(answer, feedback);
                answer.setOptionId(optionId);
                answer.setAnsweredAt(now);
            }
        }
        boolean observe = firstAnswer && answer.getAnsweredAt() != null && QuizPolicy.of(attempt.getQuizVersion()).integrityEnabled();
        if (observe) answer.setFirstAnsweredAt(now);
        var answeredCount = answers.countAnswered(attemptId);
        if (observe) integrity.observeTiming(attemptId, now);
        return new AttemptDtos.Saved(true, answeredCount, attempt.getTotalQuestions(),
                feedback ? views.feedback(answer) : null);
    }

    @Override
    @Transactional(noRollbackFor = ConflictException.class)
    public void flag(UUID identity, UUID attemptId, UUID questionId, boolean flagged) {
        if (checkedAttempt(identity, attemptId).attempt().getStatus() != AttemptStatus.IN_PROGRESS) {
            throw new ConflictException("The attempt is already closed");
        }
        answers.findByAttemptIdAndQuestionId(attemptId, questionId)
                .orElseThrow(() -> new ResourceNotFoundException("Attempt question not found")).setFlagged(flagged);
    }

    @Override
    @Transactional(noRollbackFor = ConflictException.class)
    public AttemptDtos.Result submit(UUID identity, UUID attemptId) {
        var locked = checkedAttempt(identity, attemptId);
        Attempt attempt = locked.attempt();
        Instant now = locked.now();
        if (attempt.getStatus() == AttemptStatus.IN_PROGRESS) {
            finalizer.submit(attempt, now);
        }
        return result(attempt);
    }

    @Override
    @Transactional
    public void abandon(UUID identity, UUID attemptId) {
        var locked = checkedAttempt(identity, attemptId);
        Attempt attempt = locked.attempt();
        Instant now = locked.now();
        if (attempt.getStatus() == AttemptStatus.IN_PROGRESS) {
            AttemptFinalizer.abandon(attempt, now);
        }
    }

    @Override
    @Transactional(noRollbackFor = ConflictException.class)
    public AttemptDtos.Result result(UUID identity, UUID attemptId) {
        return result(checkedAttempt(identity, attemptId).attempt());
    }

    @Override
    @Transactional(noRollbackFor = ConflictException.class)
    public LearnerDtos.Resume resumeStudent(UUID student, UUID id) {
        Attempt attempt = owned(student, id);
        Instant now = now();
        finalizer.settleIfDue(attempt, now);
        if (attempt.getStatus() != AttemptStatus.IN_PROGRESS) {
            throw new ConflictException("The attempt is already closed");
        }
        String raw = tokens.generate();
        attempt.setAccessTokenHash(tokens.hash(raw));
        attempt.setAccessExpiresAt(now.plus(java.time.Duration.ofDays(7)));
        return new LearnerDtos.Resume(id, raw, attempt.getQuizVersion().getQuiz().getCode(),
                attempt.getQuizVersion().isShowLeaderboard());
    }

    @Override
    @Transactional(noRollbackFor = ConflictException.class)
    public AttemptDtos.Result studentResult(UUID student, UUID id) {
        Attempt attempt = owned(student, id);
        finalizer.settleIfDue(attempt, now());
        return result(attempt);
    }

    private Attempt owned(UUID student, UUID id) {
        Attempt attempt = attempts.lockById(id).orElseThrow(AttemptServiceImpl::notFound);
        if (!student.equals(attempt.getStudentId())) {
            throw notFound();
        }
        return attempt;
    }

    @Override
    @Transactional
    public int expireDue() {
        Instant now = now();
        var due = attempts.lockDue(now, now.minus(AttemptFinalizer.UNTIMED_LIFETIME), EXPIRY_BATCH);
        due.forEach(attempt -> finalizer.settleIfDue(attempt, now));
        return due.size();
    }

    private LockedAttempt checkedAttempt(UUID identity, UUID id) {
        if (!id.equals(identity)) {
            throw notFound();
        }
        Attempt attempt = attempts.lockById(id).orElseThrow(AttemptServiceImpl::notFound);
        Instant now = now();
        if (!now.isBefore(attempt.getAccessExpiresAt())) {
            throw new InvalidCredentialsException("Attempt token has expired");
        }
        finalizer.settleIfDue(attempt, now);
        return new LockedAttempt(attempt, now);
    }

    private AttemptDtos.Result result(Attempt attempt) {
        if (attempt.getStatus() != AttemptStatus.SUBMITTED && attempt.getStatus() != AttemptStatus.TIMED_OUT) {
            throw new ConflictException("The attempt has no scored result");
        }
        return views.result(attempt, answers.findByAttemptIdOrderByQuestionPositionAsc(attempt.getId()));
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private record LockedAttempt(Attempt attempt, Instant now) {
    }

    private static void requireEditable(AttemptAnswer answer, boolean feedback) {
        if (feedback && answer.answered()) {
            throw new ConflictException("A practice answer is locked once feedback is available");
        }
    }

    private static ResourceNotFoundException notFound() {
        return new ResourceNotFoundException("Attempt not found");
    }
}
