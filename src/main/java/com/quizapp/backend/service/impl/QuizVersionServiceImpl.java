package com.quizapp.backend.service.impl;

import com.quizapp.backend.dtos.quiz.QuizDtos;
import com.quizapp.backend.entity.Option;
import com.quizapp.backend.entity.Question;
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
import com.quizapp.backend.service.QuestionRules;
import com.quizapp.backend.service.ProductQuizRules;
import com.quizapp.backend.service.QuizCodes;
import com.quizapp.backend.service.QuizDraftAccess;
import com.quizapp.backend.service.QuizVersionService;
import com.quizapp.backend.service.QuizViews;
import lombok.RequiredArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class QuizVersionServiceImpl implements QuizVersionService {
    private static final int CODE_RETRIES = 8;

    private final QuizDraftAccess access;
    private final QuizViews views;
    private final QuizCodes codes;
    private final QuizRepository quizzes;
    private final QuizVersionRepository versions;
    private final QuestionRepository questions;
    private final OptionRepository options;
    private final TransactionTemplate transaction;
    private final Clock clock;
    private final ProductQuizRules productRules;

    @Override
    @Transactional
    public QuizDtos.Version draft(UUID teacher, UUID quizId) {
        Quiz quiz = access.lockOwned(teacher, quizId);
        if (quiz.getStatus() != QuizStatus.PUBLISHED) {
            throw new ConflictException("Only a published quiz can open a new draft");
        }
        if (versions.findByQuizIdAndStatus(quizId, VersionStatus.DRAFT).isPresent()) {
            throw new ConflictException("This quiz already has a draft");
        }
        QuizVersion published = published(quizId);
        return views.version(copyVersion(published, quiz, published.getVersionNumber() + 1));
    }

    @Override
    public QuizDtos.Published publish(UUID teacher, UUID quizId, int revision) {
        for (int index = 0; index < CODE_RETRIES; index++) {
            try {
                return transaction.execute(status -> publishDraft(teacher, quizId, revision));
            } catch (DataIntegrityViolationException failure) {
                if (!(failure.getCause() instanceof ConstraintViolationException constraint)
                        || !"quizzes_code_key".equals(constraint.getConstraintName())) {
                    throw failure;
                }
            }
        }
        throw new ConflictException("Could not allocate a quiz code");
    }

    private QuizDtos.Published publishDraft(UUID teacher, UUID quizId, int revision) {
        QuizVersion draft = access.lockDraft(teacher, quizId, revision);
        var content = views.questions(draft.getId());
        if (content.isEmpty() || content.size() > 100) {
            throw new BusinessRuleException("Publishing requires between one and 100 questions");
        }
        productRules.validatePublication(draft, content);
        for (var question : content) {
            if (question.typed() == null) {
                QuestionRules.validate(question.text(), question.options().stream()
                        .map(option -> new QuizDtos.OptionInput(option.text(), option.correct())).toList());
            }
        }

        versions.findByQuizIdAndStatus(quizId, VersionStatus.PUBLISHED).ifPresent(previous -> {
            previous.setStatus(VersionStatus.SUPERSEDED);
            versions.flush();
        });

        Quiz quiz = draft.getQuiz();
        if (quiz.getCode() == null) {
            quiz.setCode(codes.generate());
        }
        quiz.setStatus(QuizStatus.PUBLISHED);
        draft.setStatus(VersionStatus.PUBLISHED);
        draft.setPublishedAt(clock.instant().truncatedTo(ChronoUnit.MICROS));
        versions.flush();
        return new QuizDtos.Published(quiz.getCode(), draft.getVersionNumber(), draft.getId(),
                "/play/" + quiz.getCode());
    }

    @Override
    @Transactional
    public QuizDtos.Detail copy(UUID teacher, UUID quizId, UUID versionId) {
        Quiz original = access.lockOwned(teacher, quizId);
        QuizVersion source = versionId == null
                ? versions.findFirstByQuizIdOrderByVersionNumberDesc(quizId).orElseThrow(QuizVersionServiceImpl::notFound)
                : versions.findByIdAndQuizId(versionId, quizId).orElseThrow(QuizVersionServiceImpl::notFound);

        var copy = new Quiz();
        copy.setOwner(original.getOwner());
        quizzes.save(copy);
        return views.detail(copy, copyVersion(source, copy, 1), null);
    }

    @Override
    @Transactional
    public QuizDtos.Detail archive(UUID teacher, UUID quizId) {
        Quiz quiz = access.lockOwned(teacher, quizId);
        if (quiz.getStatus() == QuizStatus.DRAFT) {
            throw new ConflictException("Only a published quiz can be archived");
        }
        if (quiz.getStatus() != QuizStatus.ARCHIVED) {
            quiz.setStatus(QuizStatus.ARCHIVED);
            quiz.setArchivedAt(clock.instant().truncatedTo(ChronoUnit.MICROS));
        }
        return views.detail(quiz, versions.findByQuizIdAndStatus(quizId, VersionStatus.DRAFT).orElse(null),
                published(quizId));
    }

    @Override
    @Transactional(readOnly = true)
    public List<QuizDtos.VersionSummary> history(UUID teacher, UUID quiz) {
        access.owned(teacher, quiz);
        return versions.findByQuizIdOrderByVersionNumberDesc(quiz).stream().map(QuizViews::summary).toList();
    }

    private QuizVersion copyVersion(QuizVersion source, Quiz quiz, int number) {
        var draft = new QuizVersion();
        draft.setQuiz(quiz);
        draft.setVersionNumber(number);
        draft.setTitle(source.getTitle());
        draft.setDescription(source.getDescription());
        draft.setCategory(source.getCategory());
        draft.setTimeLimitSec(source.getTimeLimitSec());
        draft.setShuffleQuestions(source.isShuffleQuestions());
        draft.setShuffleOptions(source.isShuffleOptions());
        draft.setShowLeaderboard(source.isShowLeaderboard());
        draft.setShowAnswerReview(source.isShowAnswerReview());
        draft.setProductSettings(source.getProductSettings());
        draft.setAccessPasswordHash(source.getAccessPasswordHash());
        versions.save(draft);

        var choices = new ArrayList<Option>();
        for (var previous : views.questions(source.getId())) {
            var question = new Question();
            question.setQuizVersion(draft);
            question.setText(previous.text());
            question.setExplanation(previous.explanation());
            question.setPosition(previous.position());
            question.setTyped(previous.typed());
            questions.save(question);
            for (var choice : previous.options()) {
                var option = new Option();
                option.setQuestion(question);
                option.setPosition(choice.position());
                option.setText(choice.text());
                option.setCorrect(choice.correct());
                choices.add(option);
            }
        }
        options.saveAll(choices);
        versions.flush();
        return draft;
    }

    private QuizVersion published(UUID quizId) {
        return versions.findByQuizIdAndStatus(quizId, VersionStatus.PUBLISHED)
                .orElseThrow(QuizVersionServiceImpl::notFound);
    }

    private static ResourceNotFoundException notFound() {
        return new ResourceNotFoundException("Quiz version not found");
    }
}
