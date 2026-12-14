package com.quizapp.backend.service;

import com.quizapp.backend.exception.BusinessRuleException;
import com.quizapp.backend.exception.ResourceNotFoundException;
import com.quizapp.backend.security.RateLimits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class AiAdvice {
    private static final Pattern CONTACT = Pattern.compile("(?i)@|https?://|(?:\\+?\\d[ ().-]*){9,}");
    private final QuizAiProvider provider;
    private final QuizReportData reports;
    private final JdbcClient jdbc;
    private final RateLimits limits;

    public record AnalyticsRequest(@NotNull UUID quizId, UUID versionId) {}
    public record GradingRequest(@NotNull UUID answerId, @NotBlank @Size(max = 2000) String excerpt, boolean privacyConfirmed) {}
    public record Result(String advice) {}
    public sealed interface Context permits Analytics, Grading {}
    public record Analytics(long completed, BigDecimal average, BigDecimal median, long passed,
                            long passEligible, long correct, long partial, long blank, long presented) implements Context {}
    public record Grading(int maxPoints, String excerpt) implements Context {}
    public static final class ProviderFailure extends RuntimeException {}

    public Result analytics(UUID owner, AnalyticsRequest input) {
        return ask(prepareAnalytics(owner, input));
    }

    public Analytics prepareAnalytics(UUID owner, AnalyticsRequest input) {
        requireConfigured();
        var summary = reports.summary(owner, input.quizId(), new QuizReportData.Filter(input.versionId(), null, null, null, null, null));
        limits.require(RateLimits.Policy.AI_ADVICE, owner.toString());
        return new Analytics(summary.completed(), summary.averagePercent(), summary.medianPercent(), summary.passes(),
                summary.passEligible(), summary.correct(), summary.partial(), summary.blank(), summary.presented());
    }

    public Result grading(UUID owner, GradingRequest input) {
        return ask(prepareGrading(owner, input));
    }

    public Grading prepareGrading(UUID owner, GradingRequest input) {
        requireConfigured();
        if (!input.privacyConfirmed() || CONTACT.matcher(input.excerpt()).find()) {
            throw new BusinessRuleException("Confirm that the excerpt does not identify the learner or include contact information");
        }
        int max = jdbc.sql("""
                select (q.product_question->>'points')::int
                from attempt_answers x join attempts a on a.id = x.attempt_id
                join questions q on q.id = x.question_id join quiz_versions v on v.id = a.quiz_version_id
                join quizzes quiz on quiz.id = v.quiz_id
                where quiz.owner_id = :owner and x.id = :answer and a.status in ('SUBMITTED','TIMED_OUT')
                and q.product_question->>'type' = 'ESSAY' and x.product_answer is not null and x.earned_points is null
                """).param("owner", owner).param("answer", input.answerId()).query(Integer.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Gradable answer not found"));
        limits.require(RateLimits.Policy.AI_ADVICE, owner.toString());
        return new Grading(max, input.excerpt().strip());
    }

    private Result ask(Context context) {
        try {
            return new Result(usableText(provider.advise(context)));
        } catch (RuntimeException failure) {
            throw new ProviderFailure();
        }
    }

    static String usableText(String advice) {
        if (advice == null || advice.isBlank() || advice.length() > 4000) throw new ProviderFailure();
        return advice.strip();
    }

    private void requireConfigured() {
        if (!provider.configured() || !provider.supportsAdvice()) throw new AiAuthoring.Unavailable();
    }
}
