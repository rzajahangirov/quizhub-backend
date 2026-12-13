package com.quizapp.backend.service;

import com.quizapp.backend.dtos.product.QuizPolicy;
import com.quizapp.backend.dtos.product.TypedQuestion;
import com.quizapp.backend.dtos.quiz.QuizDtos;
import com.quizapp.backend.entity.QuizVersion;
import com.quizapp.backend.exception.BusinessRuleException;
import com.quizapp.backend.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

@Component
@RequiredArgsConstructor
public class ProductQuizRules {
    private final PasswordEncoder passwords;

    public void apply(QuizVersion draft, QuizDtos.PatchDraft input) {
        var previous = QuizPolicy.of(draft);
        if (!input.hasProductSettings()) {
            if (draft.getProductSettings() != null && input.getShowAnswerReview() != null
                    && draft.isShowAnswerReview() != (previous.reviewPolicy() == QuizPolicy.Review.IMMEDIATE)) {
                draft.setProductSettings(policyWithReview(previous,
                        draft.isShowAnswerReview() ? QuizPolicy.Review.IMMEDIATE : QuizPolicy.Review.NEVER));
            }
            return;
        }

        var visibility = or(input.getVisibility(), previous.visibility());
        var mode = or(input.getMode(), previous.mode());
        var review = or(input.getReviewPolicy(), previous.reviewPolicy());
        var opens = input.isAvailableFromPresent() ? input.getAvailableFrom() : previous.opens();
        var closes = input.isAvailableUntilPresent() ? input.getAvailableUntil() : previous.closes();
        if (opens != null && closes != null && !opens.isBefore(closes)) {
            throw new BusinessRuleException("Opening time must precede closing time");
        }
        if (review == QuizPolicy.Review.AFTER_CLOSE && closes == null) {
            throw new BusinessRuleException("Delayed review requires a closing time");
        }

        if (input.isAccessPasswordPresent()) {
            String password = input.getAccessPassword();
            if (password != null && (password.isBlank() || password.getBytes(StandardCharsets.UTF_8).length > 72)) {
                throw new BusinessRuleException("Quiz access password is invalid");
            }
            draft.setAccessPasswordHash(password == null ? null : passwords.encode(password));
        }
        var tags = input.getTags() == null ? previous.tags()
                : input.getTags().stream().map(tag -> tag.strip().toLowerCase(Locale.ROOT)).distinct().toList();
        if (tags.stream().anyMatch(tag -> tag.length() < 2 || tag.length() > 30)) {
            throw new BusinessRuleException("Tags must have between 2 and 30 characters");
        }
        var policy = new QuizPolicy(visibility, mode, or(input.getDifficulty(), previous.difficulty()),
                or(input.getLanguage(), previous.language()), iso(opens), iso(closes), review,
                or(input.getClosePolicy(), previous.closePolicy()),
                input.isPassingPercentPresent() ? input.getPassingPercent() : previous.passingPercent(),
                input.isAttemptLimitPresent() ? input.getAttemptLimit() : previous.attemptLimit(),
                input.isPoolSizePresent() ? input.getPoolSize() : previous.poolSize(),
                or(input.getRankedEnabled(), previous.rankedEnabled()),
                or(input.getIntegrityEnabled(), previous.integrityEnabled()),
                or(input.getRatingsEnabled(), previous.ratingsEnabled()), tags, draft.getAccessPasswordHash() != null,
                or(input.getPracticeFeedback(), mode == QuizPolicy.Mode.PRACTICE && previous.practiceFeedback()));
        draft.setProductSettings(policy);
        draft.setShowAnswerReview(review == QuizPolicy.Review.IMMEDIATE);
    }

    public void validatePublication(QuizVersion draft, List<QuizDtos.QuestionView> content) {
        var policy = QuizPolicy.of(draft);
        if (policy.poolSize() != null && policy.poolSize() > content.size()) {
            throw new BusinessRuleException("Question pool size exceeds the number of questions");
        }
        if (policy.practiceFeedback() && (policy.mode() != QuizPolicy.Mode.PRACTICE || policy.reviewPolicy() != QuizPolicy.Review.IMMEDIATE
                || content.stream().anyMatch(question -> question.typed() != null && question.typed().type() == TypedQuestion.Type.ESSAY))) {
            throw new BusinessRuleException("Per-question feedback requires an auto-graded practice quiz with immediate review");
        }
        if (policy.rankedEnabled() && (policy.visibility() != QuizPolicy.Visibility.PUBLIC || policy.mode() != QuizPolicy.Mode.ASSESSMENT
                || policy.passwordRequired() || policy.poolSize() != null || content.size() < 5
                || content.stream().anyMatch(question -> question.typed() != null && question.typed().type() == TypedQuestion.Type.ESSAY))) {
            throw new BusinessRuleException("Ranked quizzes must be public assessments with at least five auto-graded questions, no password and no pool");
        }
    }

    public void requireJoin(QuizVersion version, Instant now, String supplied, boolean checkPassword) {
        var policy = QuizPolicy.of(version);
        if (policy.visibility() == QuizPolicy.Visibility.CLASSROOM
                || version.getQuiz().isPublicHidden() && policy.visibility() == QuizPolicy.Visibility.PUBLIC
                || policy.opens() != null && now.isBefore(policy.opens()) || policy.closes() != null && !now.isBefore(policy.closes())) {
            throw new ResourceNotFoundException("Quiz is not available");
        }
        String hash = version.getAccessPasswordHash();
        if (checkPassword && hash != null && (supplied == null || supplied.getBytes(StandardCharsets.UTF_8).length > 72
                || !passwords.matches(supplied, hash))) {
            throw new BusinessRuleException("A valid quiz password is required");
        }
    }

    private static QuizPolicy policyWithReview(QuizPolicy source, QuizPolicy.Review review) {
        return new QuizPolicy(source.visibility(), source.mode(), source.difficulty(), source.language(), source.availableFrom(),
                source.availableUntil(), review, source.closePolicy(), source.passingPercent(), source.attemptLimit(),
                source.poolSize(), source.rankedEnabled(), source.integrityEnabled(), source.ratingsEnabled(), source.tags(), source.passwordRequired(), source.practiceFeedback());
    }

    private static String iso(Instant value) {
        return value == null ? null : value.toString();
    }

    private static <T> T or(T input, T fallback) {
        return input == null ? fallback : input;
    }
}
