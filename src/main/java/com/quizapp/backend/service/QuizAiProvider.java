package com.quizapp.backend.service;

import com.quizapp.backend.dtos.product.TypedQuestion;

import java.util.List;

public interface QuizAiProvider {
    boolean configured();
    List<TypedQuestion> suggest(AiAuthoring.Request request, String sourceText);
    default boolean supportsAdvice() { return false; }
    default String advise(AiAdvice.Context context) { throw new AiAuthoring.Unavailable(); }
    default String adviseInBackground(AiAdvice.Context context) { return advise(context); }
}
