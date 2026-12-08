package com.quizapp.backend.service.impl;

import com.quizapp.backend.dtos.attempt.AttemptDtos;
import com.quizapp.backend.entity.Attempt;
import com.quizapp.backend.enums.AttemptStatus;
import com.quizapp.backend.exception.BusinessRuleException;
import com.quizapp.backend.exception.ConflictException;
import com.quizapp.backend.exception.InvalidCredentialsException;
import com.quizapp.backend.exception.ResourceNotFoundException;
import com.quizapp.backend.repository.AttemptAnswerRepository;
import com.quizapp.backend.repository.AttemptRepository;
import com.quizapp.backend.service.AttemptService;
import com.quizapp.backend.service.AttemptViews;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AttemptServiceImpl implements AttemptService {
    private final AttemptRepository attempts;
    private final AttemptAnswerRepository answers;
    private final AttemptViews views;
    private final Clock clock;

    @Override
    @Transactional(readOnly = true)
    public AttemptDtos.Progress progress(UUID identity, UUID attemptId) {
        requireIdentity(identity, attemptId);
        Attempt attempt = attempts.findById(attemptId).orElseThrow(AttemptServiceImpl::notFound);
        var stored = answers.findByAttemptIdOrderByQuestionPositionAsc(attemptId);
        int saved = (int) stored.stream().filter(answer -> answer.getOptionId() != null).count();
        return new AttemptDtos.Progress(attemptId, attempt.getStatus(), clock.instant(), attempt.getExpiresAt(),
                AttemptViews.quiz(attempt.getQuizVersion(), attempt.getTotalQuestions()), saved,
                attempt.getTotalQuestions(), views.questions(attempt.getQuizVersion().getId(), stored));
    }

    @Override
    @Transactional
    public AttemptDtos.Saved save(UUID identity, UUID attemptId, UUID questionId, UUID optionId) {
        requireIdentity(identity, attemptId);
        Attempt attempt = attempts.lockById(attemptId).orElseThrow(AttemptServiceImpl::notFound);
        var now = clock.instant();
        if (!now.isBefore(attempt.getAccessExpiresAt())) {
            throw new InvalidCredentialsException("Attempt token has expired");
        }
        var deadline = attempt.getExpiresAt() == null
                ? attempt.getStartedAt().plus(Duration.ofHours(24)) : attempt.getExpiresAt();
        if (attempt.getStatus() != AttemptStatus.IN_PROGRESS || !now.isBefore(deadline)) {
            throw new ConflictException("The attempt no longer accepts answers");
        }

        var answer = answers.findByAttemptIdAndQuestionId(attemptId, questionId)
                .orElseThrow(() -> new ResourceNotFoundException("Attempt question not found"));
        if (!answer.getOptionOrder().contains(optionId)) {
            throw new BusinessRuleException("Option does not belong to the question");
        }
        if (!optionId.equals(answer.getOptionId())) {
            answer.setOptionId(optionId);
            answer.setAnsweredAt(now);
        }
        return new AttemptDtos.Saved(true, answers.countByAttemptIdAndOptionIdIsNotNull(attemptId),
                attempt.getTotalQuestions());
    }

    private static void requireIdentity(UUID identity, UUID attemptId) {
        if (!attemptId.equals(identity)) {
            throw notFound();
        }
    }

    private static ResourceNotFoundException notFound() {
        return new ResourceNotFoundException("Attempt not found");
    }
}
