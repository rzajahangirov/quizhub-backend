package com.quizapp.backend.service;

import com.quizapp.backend.dtos.quiz.QuizDtos;

import com.quizapp.backend.dtos.product.TypedQuestion;
import java.util.List;
import java.util.UUID;

public interface QuestionService {
    QuizDtos.QuestionChange create(UUID teacher, UUID quiz, QuizDtos.QuestionInput input);
    QuizDtos.QuestionChange update(UUID teacher, UUID quiz, UUID question, QuizDtos.QuestionInput input);
    void delete(UUID teacher, UUID quiz, UUID question, int revision);
    QuizDtos.Version importQuestions(UUID teacher, UUID quiz, int revision, List<TypedQuestion> content);
    QuizDtos.Version copyFromBank(UUID teacher, UUID quiz, QuizDtos.OrderQuestions input);
    QuizDtos.Version reorder(UUID teacher, UUID quiz, QuizDtos.OrderQuestions input);
}
