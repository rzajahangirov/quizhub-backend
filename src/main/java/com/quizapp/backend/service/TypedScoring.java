package com.quizapp.backend.service;

import com.quizapp.backend.dtos.product.QuizPolicy;
import com.quizapp.backend.dtos.product.TypedQuestion;
import com.quizapp.backend.dtos.product.TypedQuestion.Answer;
import com.quizapp.backend.dtos.product.TypedQuestion.Type;
import com.quizapp.backend.dtos.quiz.QuizDtos.OptionInput;
import com.quizapp.backend.exception.BusinessRuleException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

public final class TypedScoring {
    private TypedScoring() {}

    public static TypedQuestion validate(TypedQuestion input) {
        if (input == null || input.type() == null) throw invalid("Question type is required");
        String text = text(input.text(), 2000, true);
        String explanation = text(input.explanation(), 2000, false);
        int points = input.points() == null ? 1 : input.points();
        if (points < 1 || points > 100) throw invalid("Question points must be between 1 and 100");
        var difficulty = input.difficulty() == null ? QuizPolicy.Difficulty.MEDIUM : input.difficulty();
        List<OptionInput> options = null;
        List<String> accepted = null;
        List<TypedQuestion.Pair> pairs = null;
        BigDecimal target = null;
        BigDecimal tolerance = null;
        String unit = null;
        String rubric = null;
        String exemplar = null;
        boolean caseSensitive = Boolean.TRUE.equals(input.caseSensitive());

        switch (input.type()) {
            case SINGLE_CHOICE, MULTIPLE_CHOICE, TRUE_FALSE -> options = choices(input);
            case SHORT_ANSWER -> {
                if (input.acceptedAnswers() == null || input.acceptedAnswers().isEmpty() || input.acceptedAnswers().size() > 10)
                    throw invalid("Short answers require between one and ten accepted values");
                accepted = input.acceptedAnswers().stream().map(value -> text(value, 500, true)).toList();
            }
            case NUMERIC -> {
                target = decimal(input.target());
                tolerance = decimal(input.tolerance());
                if (tolerance.signum() < 0) throw invalid("Numeric tolerance cannot be negative");
                unit = text(input.unit(), 30, false);
            }
            case MATCHING -> {
                if (input.pairs() == null || input.pairs().size() < 2 || input.pairs().size() > 8)
                    throw invalid("Matching requires between two and eight pairs");
                pairs = input.pairs().stream().map(pair -> {
                    if (pair == null) throw invalid("Pair is required");
                    return new TypedQuestion.Pair(text(pair.left(), 500, true), text(pair.right(), 500, true));
                }).toList();
                if (pairs.stream().map(TypedQuestion.Pair::left).distinct().count() != pairs.size()
                        || pairs.stream().map(TypedQuestion.Pair::right).distinct().count() != pairs.size())
                    throw invalid("Matching labels must be distinct on both sides");
            }
            case ESSAY -> {
                rubric = text(input.rubric(), 4000, true);
                exemplar = text(input.exemplar(), 10000, false);
            }
        }
        return new TypedQuestion(input.type(), text, points, difficulty, explanation, options, accepted, caseSensitive,
                target, tolerance, unit, pairs, rubric, exemplar, input.mediaId());
    }

    private static List<OptionInput> choices(TypedQuestion input) {
        var options = input.options();
        int min = input.type() == Type.SINGLE_CHOICE ? 4 : 2;
        int max = input.type() == Type.MULTIPLE_CHOICE ? 8 : min;
        if (options == null || options.size() < min || options.size() > max)
            throw invalid("Invalid option count for question type");
        var clean = options.stream().map(option -> {
            if (option == null || option.correct() == null) throw invalid("Option correctness is required");
            return new OptionInput(text(option.text(), 500, true), option.correct());
        }).toList();
        long correct = clean.stream().filter(OptionInput::correct).count();
        if (clean.stream().map(value -> value.text().toLowerCase(Locale.ROOT)).distinct().count() != clean.size()
                || correct < 1 || correct == clean.size() || input.type() != Type.MULTIPLE_CHOICE && correct != 1)
            throw invalid("Invalid answer key or duplicate option");
        if (input.type() == Type.TRUE_FALSE) {
            return List.of(new OptionInput("Doğru", clean.getFirst().correct()), new OptionInput("Yanlış", clean.getLast().correct()));
        }
        return clean;
    }

    public static Answer validateAnswer(TypedQuestion question, UUID id, Answer input) {
        if (input == null || input.type() != null && input.type() != question.type())
            throw invalid("Answer type does not match question");
        int supplied = (input.optionId() == null ? 0 : 1) + (input.optionIds() == null ? 0 : 1)
                + (input.text() == null ? 0 : 1) + (input.value() == null ? 0 : 1) + (input.pairs() == null ? 0 : 1);
        if (supplied != 1) throw invalid("Exactly one answer payload is required");
        var type = question.type();
        var options = optionIds(question, id);
        return switch (type) {
            case SINGLE_CHOICE, TRUE_FALSE -> {
                if (input.optionId() == null || !options.contains(input.optionId())) throw invalid("Option does not belong to this question");
                yield new Answer(type, input.optionId(), null, null, null, null);
            }
            case MULTIPLE_CHOICE -> {
                var submitted = input.optionIds();
                if (submitted == null || submitted.isEmpty() || !options.containsAll(submitted)
                        || new HashSet<>(submitted).size() != submitted.size())
                    throw invalid("Selections must be distinct options of this question");
                yield new Answer(type, null, submitted.stream().sorted().toList(), null, null, null);
            }
            case SHORT_ANSWER, ESSAY -> new Answer(type, null, null, text(input.text(), type == Type.ESSAY ? 10000 : 500, true), null, null);
            case NUMERIC -> new Answer(type, null, null, null, decimal(input.value()), null);
            case MATCHING -> {
                var submitted = input.pairs();
                var valid = matchingKey(question, id);
                if (submitted == null || !submitted.keySet().equals(valid.keySet())
                        || !new HashSet<>(submitted.values()).equals(new HashSet<>(valid.values())))
                    throw invalid("Match each left choice to a distinct right choice");
                yield new Answer(type, null, null, null, null, Map.copyOf(submitted));
            }
        };
    }

    public static boolean correct(TypedQuestion question, UUID id, Answer answer) {
        if (answer == null) return false;
        return switch (question.type()) {
            case SINGLE_CHOICE, TRUE_FALSE -> correctIds(question, id).contains(answer.optionId());
            case MULTIPLE_CHOICE -> new HashSet<>(correctIds(question, id)).equals(new HashSet<>(answer.optionIds()));
            case SHORT_ANSWER -> question.acceptedAnswers().stream().anyMatch(value ->
                    normalize(value, question.caseSensitive()).equals(normalize(answer.text(), question.caseSensitive())));
            case NUMERIC -> answer.value().subtract(question.target()).abs().compareTo(question.tolerance()) <= 0;
            case MATCHING -> matchingKey(question, id).equals(answer.pairs());
            case ESSAY -> false;
        };
    }

    public static List<UUID> optionIds(TypedQuestion question, UUID id) {
        if (question.options() != null) return ids(id, "option", question.options().size());
        if (question.pairs() != null) return ids(id, "right", question.pairs().size());
        return List.of();
    }

    public static List<UUID> correctIds(TypedQuestion question, UUID id) {
        var ids = optionIds(question, id);
        return IntStream.range(0, ids.size()).filter(index -> question.options().get(index).correct()).mapToObj(ids::get).toList();
    }

    public static Map<UUID, UUID> matchingKey(TypedQuestion question, UUID id) {
        int count = question.pairs().size();
        var left = ids(id, "left", count);
        var right = ids(id, "right", count);
        return IntStream.range(0, count).boxed().collect(Collectors.toUnmodifiableMap(left::get, right::get));
    }

    public static List<UUID> ids(UUID id, String side, int count) {
        return IntStream.range(0, count).mapToObj(index -> UUID.nameUUIDFromBytes(
                (id + ":" + side + ":" + index).getBytes(StandardCharsets.UTF_8))).toList();
    }

    private static BigDecimal decimal(BigDecimal value) {
        if (value == null || value.precision() > 25 || value.scale() > 12 || value.abs().compareTo(new BigDecimal("1E18")) > 0)
            throw invalid("Numeric value exceeds the supported precision or range");
        return value;
    }

    private static String normalize(String input, boolean caseSensitive) {
        String value = Normalizer.normalize(input.strip(), Normalizer.Form.NFC);
        return caseSensitive ? value : value.toLowerCase(Locale.ROOT);
    }

    private static String text(String value, int max, boolean required) {
        String clean = value == null ? null : value.strip();
        if (required && (clean == null || clean.isEmpty()) || clean != null && clean.length() > max)
            throw invalid("Missing text or text exceeds its length limit");
        return clean;
    }

    private static BusinessRuleException invalid(String message) {
        return new BusinessRuleException(message);
    }
}
