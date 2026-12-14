package com.quizapp.backend.service;

import com.quizapp.backend.entity.Attempt;
import com.quizapp.backend.dtos.product.TypedQuestion;
import java.math.BigDecimal;
import com.quizapp.backend.entity.AttemptAnswer;
import com.quizapp.backend.entity.Option;
import com.quizapp.backend.enums.AttemptStatus;
import com.quizapp.backend.exception.BusinessRuleException;
import com.quizapp.backend.repository.AttemptAnswerRepository;
import com.quizapp.backend.repository.OptionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
public class AttemptFinalizer {
    public static final Duration UNTIMED_LIFETIME = Duration.ofHours(24);

    private final AttemptAnswerRepository answers;
    private final OptionRepository options;
    private final Scoreboards scoreboards;
    private final Notifications notifications;

    public void settleIfDue(Attempt attempt, Instant now) {
        if (attempt.getStatus() != AttemptStatus.IN_PROGRESS) {
            return;
        }
        Instant deadline = attempt.getExpiresAt();
        if (deadline != null && !now.isBefore(deadline)) {
            grade(attempt, answers.findByAttemptIdOrderByQuestionPositionAsc(attempt.getId()),
                    AttemptStatus.TIMED_OUT, deadline);
        } else if (deadline == null) {
            Instant abandonedAt = attempt.getStartedAt().plus(UNTIMED_LIFETIME);
            if (!now.isBefore(abandonedAt)) {
                abandon(attempt, abandonedAt);
            }
        }
    }

    public void submit(Attempt attempt, Instant now) {
        var rows = answers.findByAttemptIdOrderByQuestionPositionAsc(attempt.getId());
        if (attempt.getAssignmentId() == null && attempt.getQuizVersion().getProductSettings() == null
                && rows.stream().noneMatch(AttemptAnswer::isTypedQuestion)
                && rows.stream().anyMatch(answer -> !answer.answered())) {
            throw new BusinessRuleException("Answer every question before submitting");
        }
        grade(attempt, rows, AttemptStatus.SUBMITTED, now);
    }

    public static void abandon(Attempt attempt, Instant now) {
        attempt.setStatus(AttemptStatus.ABANDONED);
        attempt.setFinishedAt(now.isBefore(attempt.getStartedAt()) ? attempt.getStartedAt() : now);
    }

    private void grade(Attempt attempt, List<AttemptAnswer> rows, AttemptStatus outcome, Instant finish) {
        var correctOptions = options.findByQuestionQuizVersionIdOrderByPositionAsc(attempt.getQuizVersion().getId())
                .stream().filter(Option::isCorrect)
                .collect(Collectors.toMap(option -> option.getQuestion().getId(), Option::getId));
        if (rows.size() != attempt.getTotalQuestions()
                || rows.stream().anyMatch(answer -> !answer.isTypedQuestion() && !correctOptions.containsKey(answer.getQuestionId()))) {
            throw new IllegalStateException("Attempt snapshot does not match its published quiz");
        }

        for (AttemptAnswer answer : rows) {
            var typed = answer.isTypedQuestion() ? answer.getQuestion().getTyped() : null;
            if (typed != null && typed.type() == TypedQuestion.Type.ESSAY && answer.answered()) {
                continue;
            }
            boolean correct = typed == null ? answer.getOptionId() != null
                    && answer.getOptionId().equals(correctOptions.get(answer.getQuestionId()))
                    : TypedScoring.correct(typed, answer.getQuestion().getAnswerScope(), answer.getProductAnswer());
            answer.setCorrect(correct);
            answer.setEarnedPoints(correct ? BigDecimal.valueOf(maxPoints(answer)) : BigDecimal.ZERO);
        }

        Instant finishedAt = finish.isBefore(attempt.getStartedAt()) ? attempt.getStartedAt() : finish;
        attempt.setStatus(outcome);
        updateTotals(attempt, rows);
        attempt.setFinishedAt(finishedAt);
        attempt.setDurationSec(Math.toIntExact(Duration.between(attempt.getStartedAt(), finishedAt).toSeconds()));
        scoreboards.credit(attempt, rows);
        if (attempt.getAssignmentId() != null && attempt.getGradingStatus() == Attempt.GradingStatus.FINALIZED) {
            notifications.add(attempt.getStudentId(), Notifications.Type.GRADE_FINALIZED, attempt.getId(), attempt.getId().toString());
        }
    }

    public static int maxPoints(AttemptAnswer answer) {
        return answer.isTypedQuestion() ? answer.getQuestion().getTyped().points() : 1;
    }

    public void updateTotals(Attempt attempt, List<AttemptAnswer> rows) {
        boolean pending = rows.stream().anyMatch(answer -> answer.getEarnedPoints() == null);
        attempt.setGradingStatus(pending ? Attempt.GradingStatus.PENDING : Attempt.GradingStatus.FINALIZED);
        attempt.setScore((int) rows.stream().filter(answer -> Boolean.TRUE.equals(answer.getCorrect())).count());
        attempt.setMaxPoints(rows.stream().mapToInt(AttemptFinalizer::maxPoints).sum());
        attempt.setEarnedPoints(pending ? null : rows.stream().map(AttemptAnswer::getEarnedPoints)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
    }
}
