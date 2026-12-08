package com.quizapp.backend.service;

import com.quizapp.backend.dtos.quiz.QuizDtos;
import com.quizapp.backend.enums.QuizStatus;
import org.springframework.data.domain.Page;

import java.util.UUID;

public interface QuizService {
    Page<QuizDtos.Summary> list(UUID teacher, String query, QuizStatus status, int page, int size);
    QuizDtos.Detail create(UUID teacher, QuizDtos.CreateQuiz input);
    QuizDtos.Detail get(UUID teacher, UUID quiz);
    QuizDtos.Version patch(UUID teacher, UUID quiz, QuizDtos.PatchDraft input);
    void delete(UUID teacher, UUID quiz);
}
