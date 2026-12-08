package com.quizapp.backend.service.impl;

import com.quizapp.backend.dtos.quiz.QuizDtos;
import com.quizapp.backend.entity.Option;
import com.quizapp.backend.entity.Question;
import com.quizapp.backend.entity.QuizVersion;
import com.quizapp.backend.exception.BusinessRuleException;
import com.quizapp.backend.exception.ConflictException;
import com.quizapp.backend.exception.ResourceNotFoundException;
import com.quizapp.backend.repository.OptionRepository;
import com.quizapp.backend.repository.QuestionRepository;
import com.quizapp.backend.repository.QuizVersionRepository;
import com.quizapp.backend.service.QuestionRules;
import com.quizapp.backend.service.QuestionService;
import com.quizapp.backend.service.QuizDraftAccess;
import com.quizapp.backend.service.QuizViews;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional
public class QuestionServiceImpl implements QuestionService {
    private final QuestionRepository questions;
    private final OptionRepository options;
    private final QuizVersionRepository versions;
    private final QuizDraftAccess access;
    private final QuizViews views;
    private final EntityManager persistence;
    private final Clock clock;

    @Override
    public QuizDtos.QuestionChange create(UUID teacher, UUID quiz, QuizDtos.QuestionInput input) {
        QuizVersion draft = access.lockDraft(teacher, quiz, input.revision());
        QuestionRules.validate(input.text(), input.options());
        long count = questions.countByQuizVersionId(draft.getId());
        if (count >= 100) {
            throw new BusinessRuleException("A quiz can contain at most 100 questions");
        }
        var question = new Question();
        question.setQuizVersion(draft);
        question.setPosition((int) count + 1);
        return save(draft, question, input);
    }

    @Override
    public QuizDtos.QuestionChange update(UUID teacher, UUID quiz, UUID questionId, QuizDtos.QuestionInput input) {
        QuizVersion draft = access.lockDraft(teacher, quiz, input.revision());
        Question question = findQuestion(draft, questionId);
        QuestionRules.validate(input.text(), input.options());
        options.deleteForQuestion(questionId);
        return save(draft, question, input);
    }

    @Override
    public void delete(UUID teacher, UUID quiz, UUID questionId, int revision) {
        QuizVersion draft = access.lockDraft(teacher, quiz, revision);
        Question question = findQuestion(draft, questionId);
        options.deleteForQuestion(questionId);
        questions.delete(question);
        questions.flush();

        deferPositionConstraint();
        int position = 1;
        for (Question remaining : questions.findByQuizVersionIdOrderByPositionAsc(draft.getId())) {
            remaining.setPosition(position++);
        }
        bump(draft);
    }

    @Override
    public QuizDtos.Version reorder(UUID teacher, UUID quiz, QuizDtos.OrderQuestions input) {
        QuizVersion draft = access.lockDraft(teacher, quiz, input.revision());
        var current = questions.findByQuizVersionIdOrderByPositionAsc(draft.getId()).stream()
                .collect(Collectors.toMap(Question::getId, Function.identity()));
        List<UUID> order = input.questionIds();
        if (order.size() != current.size() || !new HashSet<>(order).equals(current.keySet())) {
            throw new BusinessRuleException("Question order must include each draft question exactly once");
        }

        deferPositionConstraint();
        for (int index = 0; index < order.size(); index++) {
            current.get(order.get(index)).setPosition(index + 1);
        }
        bump(draft);
        persistence.refresh(draft);
        return views.version(draft);
    }

    private QuizDtos.QuestionChange save(QuizVersion draft, Question question, QuizDtos.QuestionInput input) {
        question.setText(input.text().strip());
        question.setExplanation(input.explanation() == null ? null : input.explanation().strip());
        questions.save(question);

        var choices = new ArrayList<Option>();
        int position = 1;
        for (var option : input.options()) {
            var choice = new Option();
            choice.setQuestion(question);
            choice.setText(option.text().strip());
            choice.setCorrect(option.correct());
            choice.setPosition(position++);
            choices.add(choice);
        }
        options.saveAll(choices);
        return new QuizDtos.QuestionChange(bump(draft), QuizViews.question(question, choices));
    }

    private int bump(QuizVersion draft) {
        if (versions.bumpRevision(draft.getId(), draft.getRevision(), clock.instant()) != 1) {
            throw new ConflictException("The draft revision has changed");
        }
        return draft.getRevision() + 1;
    }

    private Question findQuestion(QuizVersion draft, UUID question) {
        return questions.findByIdAndQuizVersionId(question, draft.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Draft question not found"));
    }

    private void deferPositionConstraint() {
        persistence.createNativeQuery("set constraints uq_questions_version_position deferred").executeUpdate();
    }
}
