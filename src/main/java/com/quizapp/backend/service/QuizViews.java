package com.quizapp.backend.service;

import com.quizapp.backend.dtos.quiz.QuizDtos;
import com.quizapp.backend.dtos.product.QuizPolicy;
import com.quizapp.backend.entity.Option;
import com.quizapp.backend.entity.Question;
import com.quizapp.backend.entity.Quiz;
import com.quizapp.backend.entity.QuizVersion;
import com.quizapp.backend.repository.OptionRepository;
import com.quizapp.backend.repository.QuestionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
public class QuizViews {
    private final QuestionRepository questions;
    private final OptionRepository options;

    public QuizDtos.Detail detail(Quiz quiz, QuizVersion draft, QuizVersion published) {
        var draftView = draft == null ? null : version(draft);
        var publishedView = published == null ? null : summary(published);
        return new QuizDtos.Detail(quiz.getId(), quiz.getCode(), quiz.getStatus(), quiz.getArchivedAt(),
                draftView, publishedView);
    }

    public QuizDtos.Version version(QuizVersion version) {
        return new QuizDtos.Version(version.getId(), version.getVersionNumber(), version.getStatus(),
                version.getTitle(), version.getDescription(), version.getCategory(), version.getTimeLimitSec(),
                version.isShuffleQuestions(), version.isShuffleOptions(), version.isShowLeaderboard(),
                version.isShowAnswerReview(), version.getRevision(), version.getPublishedAt(), questions(version.getId()), QuizPolicy.of(version));
    }

    public List<QuizDtos.QuestionView> questions(UUID versionId) {
        var byQuestion = options.findByQuestionQuizVersionIdOrderByPositionAsc(versionId).stream()
                .collect(Collectors.groupingBy(option -> option.getQuestion().getId()));
        return questions.findByQuizVersionIdOrderByPositionAsc(versionId).stream()
                .map(question -> question(question, byQuestion.getOrDefault(question.getId(), List.of())))
                .toList();
    }

    public static QuizDtos.QuestionView question(Question question, List<Option> options) {
        var choices = options.stream()
                .map(option -> new QuizDtos.OptionView(option.getId(), option.getText(), option.getPosition(), option.isCorrect()))
                .toList();
        return new QuizDtos.QuestionView(question.getId(), question.getText(), question.getExplanation(),
                question.getPosition(), choices, question.getTyped(), question.getAnswerScope());
    }

    public static QuizDtos.VersionSummary summary(QuizVersion version) {
        return new QuizDtos.VersionSummary(version.getId(), version.getVersionNumber(), version.getStatus(),
                version.getTitle(), version.getRevision(), version.getPublishedAt());
    }
}
