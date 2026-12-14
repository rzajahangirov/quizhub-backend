package com.quizapp.backend.service;

import com.quizapp.backend.dtos.attempt.AttemptDtos;
import com.quizapp.backend.dtos.product.QuizPolicy;
import com.quizapp.backend.dtos.product.TypedQuestion;
import com.quizapp.backend.dtos.quiz.QuizDtos;
import com.quizapp.backend.entity.Attempt;
import com.quizapp.backend.entity.AttemptAnswer;
import com.quizapp.backend.entity.QuizVersion;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

@Component
@RequiredArgsConstructor
public class AttemptViews {
    private final QuizViews quizzes;
    private final Clock clock;
    private final com.quizapp.backend.repository.OptionRepository options;

    public static AttemptDtos.QuizSnapshot quiz(QuizVersion version, int total, boolean assignment) {
        var policy = QuizPolicy.of(version);
        return new AttemptDtos.QuizSnapshot(version.getTitle(), version.getCategory(), total,
                version.getTimeLimitSec(), version.isShowLeaderboard(), version.isShowAnswerReview(),
                policy.integrityEnabled(), assignment || version.getProductSettings() != null);
    }

    public List<AttemptDtos.Question> questions(UUID versionId, List<AttemptAnswer> answers, boolean feedback) {
        return questions(quizzes.questions(versionId), answers, feedback);
    }

    public List<AttemptDtos.Question> questions(List<QuizDtos.QuestionView> content, List<AttemptAnswer> answers, boolean feedback) {
        var byId = content.stream().collect(Collectors.toMap(QuizDtos.QuestionView::id, Function.identity()));
        return answers.stream().map(answer -> {
            var question = byId.get(answer.getQuestionId());
            var typed = question.typed();
            var practice = feedback && answer.answered() ? feedback(answer, question) : null;
            if (typed == null) {
                return new AttemptDtos.Question(question.id(), question.text(), answer.getQuestionPosition(),
                        choices(question, answer), answer.getOptionId(), null, 1, null, null,
                        answer.isFlagged(), null, null, null, practice);
            }
            var matching = typed.type() == TypedQuestion.Type.MATCHING;
            return new AttemptDtos.Question(question.id(), question.text(), answer.getQuestionPosition(),
                    matching ? List.of() : choices(question, answer),
                    answer.getProductAnswer() == null ? null : answer.getProductAnswer().optionId(), typed.type(), typed.points(), typed.unit(),
                    answer.getProductAnswer(), answer.isFlagged(),
                    matching ? labels(TypedScoring.ids(question.answerScope(), "left", typed.pairs().size()),
                            typed.pairs().stream().map(TypedQuestion.Pair::left).toList()) : null,
                    matching ? choices(question, answer) : null, typed.mediaId(), practice);
        }).toList();
    }

    public AttemptDtos.Feedback feedback(AttemptAnswer answer) {
        var legacyOptions = answer.getOptionId() == null ? List.<com.quizapp.backend.entity.Option>of()
                : options.findById(answer.getOptionId()).stream().toList();
        return feedback(answer, QuizViews.question(answer.getQuestion(), legacyOptions));
    }

    private static AttemptDtos.Feedback feedback(AttemptAnswer answer, QuizDtos.QuestionView question) {
        boolean correct = question.typed() == null ? question.options().stream().anyMatch(option -> option.correct() && option.id().equals(answer.getOptionId()))
                : TypedScoring.correct(question.typed(), question.answerScope(), answer.getProductAnswer());
        return new AttemptDtos.Feedback(correct, question.explanation());
    }

    public static boolean practiceFeedback(Attempt attempt) {
        return attempt.getAssignmentId() == null && QuizPolicy.of(attempt.getQuizVersion()).practiceFeedback();
    }

    public static List<AttemptDtos.Choice> choices(QuizDtos.QuestionView question, AttemptAnswer answer) {
        var options = new HashMap<UUID, String>();
        if (question.typed() == null) {
            question.options().forEach(option -> options.put(option.id(), option.text()));
        } else {
            var typed = question.typed();
            List<String> values = typed.pairs() != null ? typed.pairs().stream().map(TypedQuestion.Pair::right).toList()
                    : typed.options() == null ? List.of() : typed.options().stream().map(QuizDtos.OptionInput::text).toList();
            labels(TypedScoring.optionIds(typed, question.answerScope()), values).forEach(choice -> options.put(choice.id(), choice.text()));
        }
        return answer.getOptionOrder().stream().map(id -> new AttemptDtos.Choice(id, options.get(id))).toList();
    }

    private static List<AttemptDtos.Choice> labels(List<UUID> ids, List<String> values) {
        return IntStream.range(0, ids.size()).mapToObj(index -> new AttemptDtos.Choice(ids.get(index), values.get(index))).toList();
    }

    public AttemptDtos.Result result(Attempt attempt, List<AttemptAnswer> answers) {
        int unanswered = (int) answers.stream().filter(answer -> !answer.answered()).count();
        int partial = (int) answers.stream().filter(answer -> answer.getEarnedPoints() != null
                && answer.getEarnedPoints().signum() > 0 && !Boolean.TRUE.equals(answer.getCorrect())).count();
        int pending = (int) answers.stream().filter(answer -> answer.answered() && answer.getCorrect() == null).count();
        int max = attempt.getMaxPoints() == null ? attempt.getTotalQuestions() : attempt.getMaxPoints();
        BigDecimal earned = attempt.getGradingStatus() == Attempt.GradingStatus.PENDING ? null
                : attempt.getEarnedPoints() == null ? BigDecimal.valueOf(attempt.getScore()) : attempt.getEarnedPoints();
        BigDecimal numerator = earned == null ? null : earned.movePointRight(2);
        BigDecimal percent = numerator == null ? null : numerator.divide(BigDecimal.valueOf(max), 2, RoundingMode.HALF_UP);
        var policy = QuizPolicy.of(attempt.getQuizVersion());
        Boolean passed = numerator == null || policy.passingPercent() == null ? null
                : numerator.compareTo(policy.passingPercent().multiply(BigDecimal.valueOf(max))) >= 0;
        var release = policy.reviewPolicy() == QuizPolicy.Review.AFTER_CLOSE ? policy.closes() : null;
        boolean available = policy.reviewPolicy() == QuizPolicy.Review.IMMEDIATE || release != null && !clock.instant().isBefore(release);
        List<AttemptDtos.Review> review = available && pending == 0 ? review(attempt.getQuizVersion().getId(), answers) : null;
        return new AttemptDtos.Result(attempt.getId(), attempt.getStatus(), attempt.getScore(), attempt.getTotalQuestions(),
                percent, attempt.getScore(), attempt.getTotalQuestions() - attempt.getScore() - unanswered - partial - pending,
                unanswered, attempt.getDurationSec(), attempt.getFinishedAt(), review, earned == null ? null : earned.setScale(2), max, partial, pending, passed,
                pending == 0 ? Attempt.GradingStatus.FINALIZED : Attempt.GradingStatus.PENDING, release);
    }

    private List<AttemptDtos.Review> review(UUID version, List<AttemptAnswer> answers) {
        var content = quizzes.questions(version).stream().collect(Collectors.toMap(QuizDtos.QuestionView::id, Function.identity()));
        return answers.stream().map(answer -> {
            var question = content.get(answer.getQuestionId());
            var typed = question.typed();
            UUID correct = typed == null ? question.options().stream().filter(QuizDtos.OptionView::correct)
                    .map(QuizDtos.OptionView::id).findFirst().orElseThrow() : null;
            var points = answer.getEarnedPoints() != null ? answer.getEarnedPoints() : Boolean.TRUE.equals(answer.getCorrect())
                    ? BigDecimal.ONE : BigDecimal.ZERO;
            return new AttemptDtos.Review(question.id(), question.text(), choices(question, answer),
                    answer.getOptionId(), correct, question.explanation(), Boolean.TRUE.equals(answer.getCorrect()),
                    typed == null ? null : typed.type(), answer.getProductAnswer(), typed, points.setScale(2),
                    typed == null ? 1 : typed.points(), answer.getGradeFeedback());
        }).toList();
    }
}
