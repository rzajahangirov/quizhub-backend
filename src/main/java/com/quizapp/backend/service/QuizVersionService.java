package com.quizapp.backend.service;

import com.quizapp.backend.dtos.quiz.QuizDtos;

import java.util.List;
import java.util.UUID;

public interface QuizVersionService {
    QuizDtos.Version draft(UUID teacher, UUID quiz);
    QuizDtos.Published publish(UUID teacher, UUID quiz, int revision);
    QuizDtos.Detail copy(UUID teacher, UUID quiz, UUID versionId);
    QuizDtos.Detail archive(UUID teacher, UUID quiz);
    List<QuizDtos.VersionSummary> history(UUID teacher, UUID quiz);
}
