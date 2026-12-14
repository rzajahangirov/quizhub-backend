package com.quizapp.backend.service;

import com.quizapp.backend.dtos.product.TypedQuestion;
import com.quizapp.backend.dtos.product.TypedQuestion.Answer;
import com.quizapp.backend.dtos.product.TypedQuestion.Type;
import com.quizapp.backend.dtos.quiz.QuizDtos.OptionInput;
import com.quizapp.backend.exception.BusinessRuleException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TypedScoringTest {
    private final UUID scope = UUID.randomUUID();

    @Test
    void choiceTypesRejectForeignOptionsAndRequireExactCorrectSets() {
        var choices = List.of(new OptionInput("A", true), new OptionInput("B", false),
                new OptionInput("C", false), new OptionInput("D", false));
        var single = type(Type.SINGLE_CHOICE, choices, null, null);
        var binary = type(Type.TRUE_FALSE, choices.subList(0, 2), null, null);
        for (var question : List.of(single, binary)) {
            var correct = TypedScoring.optionIds(question, scope).getFirst();
            assertThat(TypedScoring.correct(question, scope, TypedScoring.validateAnswer(question, scope,
                    new Answer(question.type(), correct, null, null, null, null)))).isTrue();
            assertThatThrownBy(() -> TypedScoring.validateAnswer(question, scope,
                    new Answer(question.type(), UUID.randomUUID(), null, null, null, null)))
                    .isInstanceOf(BusinessRuleException.class);
        }

        var multiple = type(Type.MULTIPLE_CHOICE,
                List.of(new OptionInput("A", true), new OptionInput("B", true), new OptionInput("C", false)), null, null);
        var options = TypedScoring.optionIds(multiple, scope);
        assertThat(TypedScoring.correct(multiple, scope, new Answer(Type.MULTIPLE_CHOICE, null,
                List.of(options.get(1), options.getFirst()), null, null, null))).isTrue();
        assertThat(TypedScoring.correct(multiple, scope, new Answer(Type.MULTIPLE_CHOICE, null,
                List.of(options.getFirst()), null, null, null))).isFalse();
        assertThatThrownBy(() -> TypedScoring.validateAnswer(multiple, scope, new Answer(Type.MULTIPLE_CHOICE, null,
                List.of(options.getFirst(), options.getFirst()), null, null, null))).isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void textNormalizationAndMatchingAreExact() {
        var shortText = type(Type.SHORT_ANSWER, null, List.of("Café"), null);
        assertThat(TypedScoring.correct(shortText, scope,
                new Answer(Type.SHORT_ANSWER, null, null, " CAFE\u0301 ", null, null))).isTrue();

        var pairs = type(Type.MATCHING, null, null, List.of(new TypedQuestion.Pair("A", "1"), new TypedQuestion.Pair("B", "2")));
        var correct = TypedScoring.matchingKey(pairs, scope);
        assertThat(TypedScoring.correct(pairs, scope, TypedScoring.validateAnswer(pairs, scope,
                new Answer(Type.MATCHING, null, null, null, null, correct)))).isTrue();
        assertThatThrownBy(() -> TypedScoring.validateAnswer(pairs, scope,
                new Answer(Type.MATCHING, null, null, null, null, TypedScoring.matchingKey(pairs, UUID.randomUUID()))))
                .isInstanceOf(BusinessRuleException.class);
    }

    private static TypedQuestion type(Type type, List<OptionInput> options, List<String> accepted, List<TypedQuestion.Pair> pairs) {
        return TypedScoring.validate(new TypedQuestion(type, "Question", 1, null, null,
                options, accepted, false, null, null, null, pairs, null, null, null));
    }
}
