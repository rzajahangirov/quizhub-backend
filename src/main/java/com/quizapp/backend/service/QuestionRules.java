package com.quizapp.backend.service;

import com.quizapp.backend.dtos.quiz.QuizDtos.OptionInput;
import com.quizapp.backend.exception.BusinessRuleException;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;

public final class QuestionRules {
    private QuestionRules() {
    }

    public static void validate(String text, List<OptionInput> options) {
        if (text == null || text.isBlank()) {
            throw new BusinessRuleException("Question text is required");
        }
        if (options == null || options.size() != 4) {
            throw new BusinessRuleException("Each question must have exactly four options");
        }
        var distinct = new HashSet<String>();
        int correct = 0;
        for (OptionInput option : options) {
            if (option == null || option.text() == null || option.text().isBlank()
                    || !distinct.add(option.text().strip().toLowerCase(Locale.ROOT))) {
                throw new BusinessRuleException("Options must be non-empty and distinct");
            }
            if (Boolean.TRUE.equals(option.correct())) {
                correct++;
            }
        }
        if (correct != 1) {
            throw new BusinessRuleException("Each question must have exactly one correct option");
        }
    }
}
