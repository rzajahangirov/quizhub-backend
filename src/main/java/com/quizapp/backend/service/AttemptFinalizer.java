package com.quizapp.backend.service;

import com.quizapp.backend.entity.Attempt;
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
        if (rows.stream().anyMatch(answer -> answer.getOptionId() == null)) {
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
                || rows.stream().anyMatch(answer -> !correctOptions.containsKey(answer.getQuestionId()))) {
            throw new IllegalStateException("Attempt snapshot does not match its published quiz");
        }

        int score = 0;
        for (AttemptAnswer answer : rows) {
            boolean correct = answer.getOptionId() != null
                    && answer.getOptionId().equals(correctOptions.get(answer.getQuestionId()));
            answer.setCorrect(correct);
            if (correct) {
                score++;
            }
        }

        Instant finishedAt = finish.isBefore(attempt.getStartedAt()) ? attempt.getStartedAt() : finish;
        attempt.setStatus(outcome);
        attempt.setScore(score);
        attempt.setFinishedAt(finishedAt);
        attempt.setDurationSec(Math.toIntExact(Duration.between(attempt.getStartedAt(), finishedAt).toSeconds()));
    }
}
