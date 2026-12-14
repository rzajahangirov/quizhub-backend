package com.quizapp.backend.service.impl;

import com.quizapp.backend.dtos.quiz.QuizDtos;
import com.quizapp.backend.entity.Quiz;
import com.quizapp.backend.entity.QuizVersion;
import com.quizapp.backend.enums.QuizStatus;
import com.quizapp.backend.enums.VersionStatus;
import com.quizapp.backend.exception.BusinessRuleException;
import com.quizapp.backend.exception.ConflictException;
import com.quizapp.backend.exception.ResourceNotFoundException;
import com.quizapp.backend.repository.OptionRepository;
import com.quizapp.backend.repository.QuestionRepository;
import com.quizapp.backend.repository.QuizRepository;
import com.quizapp.backend.repository.QuizVersionRepository;
import com.quizapp.backend.repository.TeacherRepository;
import com.quizapp.backend.service.QuizDraftAccess;
import com.quizapp.backend.service.ProductQuizRules;
import com.quizapp.backend.service.QuizService;
import com.quizapp.backend.service.QuizViews;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class QuizServiceImpl implements QuizService {
    private final QuizRepository quizzes;
    private final QuizVersionRepository versions;
    private final TeacherRepository teachers;
    private final QuestionRepository questions;
    private final OptionRepository options;
    private final QuizDraftAccess access;
    private final QuizViews views;
    private final ProductQuizRules productRules;

    @Override
    public Page<QuizDtos.Summary> list(UUID teacher, String query, QuizStatus status, int page, int size) {
        String pattern = query == null || query.isBlank() ? "" : "%" + query.strip().toLowerCase(Locale.ROOT)
                .replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        var result = quizzes.findOwned(teacher, status == null, status == null ? QuizStatus.DRAFT : status, pattern,
                PageRequest.of(page, size, Sort.by(Sort.Order.desc("updatedAt"), Sort.Order.asc("id"))));
        if (result.isEmpty()) {
            return result.map(quiz -> summary(quiz, null));
        }
        var latest = versions.findLatest(result.stream().map(Quiz::getId).toList()).stream()
                .collect(Collectors.toMap(v -> v.getQuiz().getId(), Function.identity()));
        return result.map(quiz -> summary(quiz, latest.get(quiz.getId())));
    }

    @Override
    @Transactional
    public QuizDtos.Detail create(UUID teacher, QuizDtos.CreateQuiz input) {
        var owner = teachers.findById(teacher).orElseThrow(() -> new ResourceNotFoundException("Teacher not found"));
        var quiz = new Quiz();
        quiz.setOwner(owner);
        quizzes.save(quiz);

        var draft = new QuizVersion();
        draft.setQuiz(quiz);
        draft.setVersionNumber(1);
        draft.setTitle(input.title());
        draft.setDescription(input.description());
        draft.setCategory(input.category());
        versions.saveAndFlush(draft);
        return views.detail(quiz, draft, null);
    }

    @Override
    public QuizDtos.Detail get(UUID teacher, UUID quizId) {
        Quiz quiz = access.owned(teacher, quizId);
        var draft = versions.findByQuizIdAndStatus(quizId, VersionStatus.DRAFT).orElse(null);
        var published = versions.findByQuizIdAndStatus(quizId, VersionStatus.PUBLISHED).orElse(null);
        return views.detail(quiz, draft, published);
    }

    @Override
    @Transactional
    public QuizDtos.Version patch(UUID teacher, UUID quiz, QuizDtos.PatchDraft input) {
        QuizVersion draft = access.lockDraft(teacher, quiz, input.getRevision());
        if (input.getTitle() != null) {
            draft.setTitle(required(input.getTitle()));
        }
        if (input.getCategory() != null) {
            draft.setCategory(required(input.getCategory()));
        }
        if (input.isDescriptionPresent()) {
            draft.setDescription(input.getDescription() == null ? null : input.getDescription().strip());
        }
        if (input.isTimeLimitPresent()) {
            var limit = input.getTimeLimitSec();
            if (limit != null && (limit < 30 || limit > 7200)) {
                throw new BusinessRuleException("Time limit must be between 30 and 7200 seconds");
            }
            draft.setTimeLimitSec(limit);
        }
        if (input.getShuffleQuestions() != null) {
            draft.setShuffleQuestions(input.getShuffleQuestions());
        }
        if (input.getShuffleOptions() != null) {
            draft.setShuffleOptions(input.getShuffleOptions());
        }
        if (input.getShowLeaderboard() != null) {
            draft.setShowLeaderboard(input.getShowLeaderboard());
        }
        if (input.getShowAnswerReview() != null) {
            draft.setShowAnswerReview(input.getShowAnswerReview());
        }
        productRules.apply(draft, input);
        versions.flush();
        return views.version(draft);
    }

    @Override
    @Transactional
    public void delete(UUID teacher, UUID quizId) {
        Quiz quiz = access.lockOwned(teacher, quizId);
        if (quiz.getStatus() != QuizStatus.DRAFT || quiz.getCode() != null) {
            throw new ConflictException("Only never-published quizzes can be deleted");
        }
        for (QuizVersion version : versions.findByQuizIdOrderByVersionNumberDesc(quizId)) {
            options.deleteForVersion(version.getId());
            questions.deleteAll(questions.findByQuizVersionIdOrderByPositionAsc(version.getId()));
            questions.flush();
            versions.delete(version);
        }
        versions.flush();
        quizzes.delete(quiz);
    }

    private static QuizDtos.Summary summary(Quiz quiz, QuizVersion version) {
        return new QuizDtos.Summary(quiz.getId(), quiz.getCode(), quiz.getStatus(),
                version == null ? null : version.getTitle(), version == null ? null : version.getCategory(),
                version != null && version.getUpdatedAt().isAfter(quiz.getUpdatedAt())
                        ? version.getUpdatedAt() : quiz.getUpdatedAt(),
                version == null ? null : version.getVersionNumber());
    }

    private static String required(String value) {
        if (value.isBlank()) {
            throw new BusinessRuleException("Title and category cannot be blank");
        }
        return value.strip();
    }
}
