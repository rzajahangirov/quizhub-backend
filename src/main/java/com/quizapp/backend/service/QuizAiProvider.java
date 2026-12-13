package com.quizapp.backend.service;

import com.quizapp.backend.dtos.product.TypedQuestion;

import java.util.List;

public interface QuizAiProvider {
    boolean configured();
    List<TypedQuestion> suggest(AiAuthoring.Request request, String sourceText);
}
