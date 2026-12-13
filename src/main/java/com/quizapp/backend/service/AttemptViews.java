package com.quizapp.backend.service;

import com.quizapp.backend.dtos.attempt.AttemptDtos;
import com.quizapp.backend.dtos.quiz.QuizDtos;
import com.quizapp.backend.entity.Attempt;
import com.quizapp.backend.entity.AttemptAnswer;
import com.quizapp.backend.entity.QuizVersion;
import com.quizapp.backend.dtos.product.QuizPolicy;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
public class AttemptViews {
    private final QuizViews quizzes;

    public static AttemptDtos.QuizSnapshot quiz(QuizVersion version, int total) {
        return new AttemptDtos.QuizSnapshot(version.getTitle(), version.getCategory(), total,
                version.getTimeLimitSec(), version.isShowLeaderboard(), version.isShowAnswerReview(),
                QuizPolicy.of(version).integrityEnabled(), false);
    }

    public List<AttemptDtos.Question> questions(UUID versionId, List<AttemptAnswer> answers) {
        return questions(quizzes.questions(versionId), answers);
    }

    public List<AttemptDtos.Question> questions(List<QuizDtos.QuestionView> content, List<AttemptAnswer> answers) {
        var byId = content.stream().collect(Collectors.toMap(QuizDtos.QuestionView::id, Function.identity()));
        return answers.stream().map(answer -> {
            var question = byId.get(answer.getQuestionId());
            return new AttemptDtos.Question(question.id(), question.text(), answer.getQuestionPosition(),
                    choices(question, answer), answer.getOptionId());
        }).toList();
    }

    public static List<AttemptDtos.Choice> choices(QuizDtos.QuestionView question, AttemptAnswer answer) {
        var options = question.options().stream().collect(Collectors.toMap(QuizDtos.OptionView::id, Function.identity()));
        return answer.getOptionOrder().stream()
                .map(options::get).map(option -> new AttemptDtos.Choice(option.id(), option.text())).toList();
    }

    public AttemptDtos.Result result(Attempt attempt, List<AttemptAnswer> answers) {
        int unanswered = (int) answers.stream().filter(answer -> answer.getOptionId() == null).count();
        var counts = ScoreRules.calculate(attempt.getScore(), attempt.getTotalQuestions(), unanswered);
        List<AttemptDtos.Review> review = attempt.getQuizVersion().isShowAnswerReview()
                ? review(attempt.getQuizVersion().getId(), answers) : null;
        return new AttemptDtos.Result(attempt.getId(), attempt.getStatus(), attempt.getScore(),
                attempt.getTotalQuestions(), counts.percent(), counts.correct(), counts.incorrect(),
                counts.unanswered(), attempt.getDurationSec(), attempt.getFinishedAt(), review);
    }

    private List<AttemptDtos.Review> review(UUID version, List<AttemptAnswer> answers) {
        var content = quizzes.questions(version).stream()
                .collect(Collectors.toMap(QuizDtos.QuestionView::id, Function.identity()));
        return answers.stream().map(answer -> {
            var question = content.get(answer.getQuestionId());
            UUID correct = question.options().stream().filter(QuizDtos.OptionView::correct)
                    .map(QuizDtos.OptionView::id).findFirst().orElseThrow();
            return new AttemptDtos.Review(question.id(), question.text(), choices(question, answer),
                    answer.getOptionId(), correct, question.explanation(), Boolean.TRUE.equals(answer.getCorrect()));
        }).toList();
    }
}
