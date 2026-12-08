package com.quizapp.backend.service;

import com.quizapp.backend.dtos.quiz.QuizDtos.OptionInput;
import com.quizapp.backend.exception.BusinessRuleException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class QuestionRulesTest {
    @Test
    void acceptsFourDistinctOptionsWithOneCorrectAnswer() {
        assertThatCode(() -> QuestionRules.validate("Question",
                List.of(new OptionInput("A", true), new OptionInput("B", false),
                        new OptionInput("C", false), new OptionInput("D", false))))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsDuplicateOptionsAfterTrimmingAndFoldingCase() {
        assertThatThrownBy(() -> QuestionRules.validate("Question",
                List.of(new OptionInput("A", true), new OptionInput(" a ", false),
                        new OptionInput("C", false), new OptionInput("D", false))))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void rejectsMultipleCorrectOptions() {
        assertThatThrownBy(() -> QuestionRules.validate("Question",
                List.of(new OptionInput("A", true), new OptionInput("B", true),
                        new OptionInput("C", false), new OptionInput("D", false))))
                .isInstanceOf(BusinessRuleException.class);
    }
}
