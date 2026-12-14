package com.quizapp.backend.service;

import com.quizapp.backend.dtos.auth.request.RegisterRequestDto;
import com.quizapp.backend.dtos.product.LearnerDtos;
import com.quizapp.backend.dtos.product.QuizPolicy;
import com.quizapp.backend.dtos.user.response.UserResponseDto;
import com.quizapp.backend.enums.AttemptStatus;
import com.quizapp.backend.exception.BusinessRuleException;
import com.quizapp.backend.exception.DuplicateResourceException;
import com.quizapp.backend.exception.ResourceNotFoundException;
import com.quizapp.backend.payloads.PaginationPayload;
import com.quizapp.backend.repository.CatalogReader;
import com.quizapp.backend.repository.LearnerRepository;
import com.quizapp.backend.repository.LearningReader;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class LearnerService {
    private final LearnerRepository learners;
    private final CatalogReader catalog;
    private final LearningReader learning;
    private final AuthService auth;
    private final Clock clock;

    @Transactional
    public UserResponseDto register(RegisterRequestDto input) {
        UserResponseDto account = auth.registerStudent(input);
        learners.create(account.id());
        return account;
    }

    public LearnerDtos.Profile profile(UUID id) {
        return learners.profile(id, false);
    }

    @Transactional
    public LearnerDtos.Profile update(UUID student, LearnerDtos.Profile input) {
        String alias = input.alias().strip();
        boolean questions = input.dailyGoalType() == LearnerDtos.Goal.QUESTIONS;
        if (alias.length() < 2 || input.dailyGoalValue() < (questions ? 5 : 1) || input.dailyGoalValue() > (questions ? 100 : 20)
                || alias.contains("@") || alias.codePoints().anyMatch(Character::isISOControl)) {
            throw new BusinessRuleException("Alias or daily goal is invalid");
        }
        var normalized = new LearnerDtos.Profile(alias, input.leaderboardOptIn(), input.dailyGoalType(), input.dailyGoalValue());
        try {
            learners.update(student, normalized);
        } catch (DataIntegrityViolationException duplicate) {
            throw new DuplicateResourceException("This learner alias is already used");
        }
        return normalized;
    }

    public LearnerDtos.Dashboard dashboard(UUID student) {
        var profile = profile(student);
        var recent = learning.history(student, "", "", 0, 8).getContent().stream()
                .filter(attempt -> attempt.status() != AttemptStatus.IN_PROGRESS).limit(5).toList();
        var active = learning.history(student, "", AttemptStatus.IN_PROGRESS.name(), 0, 5).getContent();
        return new LearnerDtos.Dashboard(profile, learning.progress(student, 30, now(), profile, "", ""), recent, active,
                catalog.recommended(student));
    }

    public LearnerDtos.Progress progress(UUID student, int days, QuizPolicy.Mode mode, String category) {
        if (!Set.of(0, 7, 30, 90).contains(days)) {
            throw new BusinessRuleException("Unsupported learning period");
        }
        return learning.progress(student, days, now(), profile(student), mode == null ? "" : mode.name(), category);
    }

    public PaginationPayload<LearnerDtos.AttemptSummary> history(UUID student, QuizPolicy.Mode mode,
                                                                 AttemptStatus status, UUID classroomId, UUID assignmentId, int page, int size) {
        return learning.history(student, mode == null ? "" : mode.name(), status == null ? "" : status.name(),
                classroomId, assignmentId, page, size);
    }

    public LearnerDtos.HistoryFilters historyFilters(UUID student) {
        return learning.historyFilters(student);
    }

    public PaginationPayload<LearnerDtos.PersonalRecord> records(UUID student, int page, int size) {
        return learning.records(student, page, size);
    }

    public LearnerDtos.CatalogQuiz visibleQuiz(UUID quizId) {
        return catalog.visible(quizId).orElseThrow(() -> new ResourceNotFoundException("Public quiz not found"));
    }

    @Transactional
    public void bookmark(UUID student, UUID quizId, boolean add) {
        if (add) visibleQuiz(quizId);
        learners.bookmark(student, quizId, add);
    }

    @Transactional
    public LearnerDtos.Rating rate(UUID student, UUID quizId, LearnerDtos.Rating rating) {
        visibleQuiz(quizId);
        if (!learners.mayRate(student, quizId)) {
            throw new BusinessRuleException("A finished attempt and enabled ratings are required");
        }
        learners.rate(student, quizId, rating.rating());
        return rating;
    }

    private OffsetDateTime now() {
        return clock.instant().atOffset(ZoneOffset.UTC);
    }
}
