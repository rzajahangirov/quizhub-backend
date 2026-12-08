package com.quizapp.backend.service;

import com.quizapp.backend.entity.Quiz;
import com.quizapp.backend.entity.QuizVersion;
import com.quizapp.backend.enums.QuizStatus;
import com.quizapp.backend.enums.VersionStatus;
import com.quizapp.backend.exception.ConflictException;
import com.quizapp.backend.exception.ResourceNotFoundException;
import com.quizapp.backend.repository.QuizRepository;
import com.quizapp.backend.repository.QuizVersionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
@RequiredArgsConstructor
public class QuizDraftAccess {
    private final QuizRepository quizzes;
    private final QuizVersionRepository versions;

    public Quiz owned(UUID teacher, UUID quiz) {
        return quizzes.findByIdAndOwnerId(quiz, teacher)
                .orElseThrow(QuizDraftAccess::notFound);
    }

    public Quiz lockOwned(UUID teacher, UUID quiz) {
        return quizzes.lockOwned(quiz, teacher).orElseThrow(QuizDraftAccess::notFound);
    }

    public QuizVersion lockDraft(UUID teacher, UUID quiz, int revision) {
        Quiz owned = lockOwned(teacher, quiz);
        if (owned.getStatus() == QuizStatus.ARCHIVED) {
            throw new ConflictException("Archived quizzes cannot be edited");
        }

        QuizVersion version = versions.findByQuizIdAndStatus(quiz, VersionStatus.DRAFT)
                .orElseThrow(() -> new ConflictException("The quiz has no draft"));
        if (version.getRevision() != revision) {
            throw new ConflictException("The draft revision has changed");
        }
        return version;
    }

    private static ResourceNotFoundException notFound() {
        return new ResourceNotFoundException("Quiz not found");
    }
}
