package com.quizapp.backend.dtos.product;

import com.quizapp.backend.dtos.quiz.QuizDtos.OptionInput;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record TypedQuestion(Type type, String text, Integer points, QuizPolicy.Difficulty difficulty,
                            String explanation, List<OptionInput> options, List<String> acceptedAnswers,
                            Boolean caseSensitive, BigDecimal target, BigDecimal tolerance, String unit,
                            List<Pair> pairs, String rubric, String exemplar, UUID mediaId) {
    public enum Type { SINGLE_CHOICE, MULTIPLE_CHOICE, TRUE_FALSE, SHORT_ANSWER, NUMERIC, MATCHING, ESSAY }
    public record Pair(String left, String right) {}
    public record Answer(Type type, UUID optionId, List<UUID> optionIds, String text, BigDecimal value, Map<UUID, UUID> pairs) {}
}
