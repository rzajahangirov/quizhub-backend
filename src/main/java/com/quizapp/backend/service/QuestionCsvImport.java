package com.quizapp.backend.service;

import com.quizapp.backend.dtos.product.TypedQuestion;
import com.quizapp.backend.dtos.quiz.QuizDtos;
import com.quizapp.backend.exception.BusinessRuleException;
import com.quizapp.backend.exception.ResourceNotFoundException;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVRecord;
import org.apache.commons.csv.DuplicateHeaderMode;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

@Service
@RequiredArgsConstructor
public class QuestionCsvImport {
    public static final String TEMPLATE = "type,text,points,explanation,option1,option2,option3,option4,correct\r\n"
            + "SINGLE_CHOICE,What is 2 + 2?,1,Add two and two,4,5,6,7,1\r\n"
            + "TRUE_FALSE,Water can freeze,1,,True,False,,,1\r\n";
    private static final List<String> HEADER = List.of("type","text","points","explanation","option1","option2","option3","option4","correct");
    private static final CSVFormat FORMAT = CSVFormat.RFC4180.builder().setHeader().setSkipHeaderRecord(true)
            .setDuplicateHeaderMode(DuplicateHeaderMode.DISALLOW).get();
    private final JdbcClient jdbc;
    private final QuizDraftAccess access;
    private final QuestionService questions;
    private final QuestionBanks banks;
    private final ObjectMapper json;

    public record Row(long row, String text, List<String> errors) {}
    public record Preview(UUID importId, List<Row> rows, boolean valid) {}
    public record BankApply(@NotNull UUID importId) {}
    public record Imported(int imported) {}
    public record Apply(@NotNull UUID importId, @NotNull @Min(0) Integer revision) {}

    @Transactional
    public Preview preview(UUID owner, UUID quiz, MultipartFile file) {
        access.owned(owner, quiz);
        return preview(owner, quiz, null, file);
    }

    @Transactional
    public Preview previewBank(UUID owner, UUID bank, MultipartFile file) {
        if (banks.get(owner, bank).archived()) {
            throw new com.quizapp.backend.exception.ConflictException("The question bank is archived");
        }
        return preview(owner, null, bank, file);
    }

    private Preview preview(UUID owner, UUID quiz, UUID bank, MultipartFile file) {
        if (file.isEmpty() || file.getSize() > 2 * 1024 * 1024) {
            throw new BusinessRuleException("Select a CSV file up to 2 MB");
        }
        var rows = new ArrayList<Row>();
        var validated = new ArrayList<TypedQuestion>();
        try (var input = file.getInputStream()) {
            String csv = StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(input.readAllBytes())).toString();
            try (var parsed = FORMAT.parse(new StringReader(csv.startsWith("\ufeff") ? csv.substring(1) : csv))) {
                if (!parsed.getHeaderNames().equals(HEADER)) {
                    throw new BusinessRuleException("CSV headers must match the downloadable template");
                }
                for (var row : parsed) {
                    if (rows.size() >= 500) {
                        throw new BusinessRuleException("CSV preview is limited to 500 rows");
                    }
                    long number = row.getRecordNumber() + 1;
                    String sample = row.size() > 1 ? row.get(1).substring(0, Math.min(row.get(1).length(), 200)) : "";
                    try {
                        validated.add(question(row));
                        rows.add(new Row(number, sample, List.of()));
                    } catch (BusinessRuleException error) {
                        rows.add(new Row(number, sample, List.of(error.getMessage())));
                    }
                }
            }
        } catch (IOException | UncheckedIOException | IllegalArgumentException error) {
            throw new BusinessRuleException("Could not read a valid UTF-8 CSV file");
        }
        if (rows.isEmpty()) {
            throw new BusinessRuleException("CSV contains no questions");
        }
        if (rows.size() != validated.size()) {
            return new Preview(null, rows, false);
        }
        UUID id = jdbc.sql("""
                insert into question_imports (quiz_id, bank_id, owner_id, questions, expires_at)
                values (:quiz, :bank, :owner, cast(:questions as jsonb), now() + interval '30 minutes') returning id
                """).param("quiz", quiz).param("bank", bank).param("owner", owner).param("questions", json.writeValueAsString(validated))
                .query(UUID.class).single();
        return new Preview(id, rows, true);
    }

    @Transactional
    public QuizDtos.Version apply(UUID owner, UUID quiz, Apply input) {
        var content = jdbc.sql("""
                delete from question_imports where id = :id and owner_id = :owner and quiz_id = :quiz and expires_at > now()
                returning questions
                """).param("id", input.importId()).param("owner", owner).param("quiz", quiz)
                .query((rs, row) -> List.of(json.readValue(rs.getString(1), TypedQuestion[].class))).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Question import preview is missing or expired"));
        return questions.importQuestions(owner, quiz, input.revision(), content);
    }

    @Transactional
    public Imported applyBank(UUID owner, UUID bank, BankApply input) {
        var content = jdbc.sql("""
                delete from question_imports where id = :id and owner_id = :owner and bank_id = :bank and expires_at > now()
                returning questions
                """).param("id", input.importId()).param("owner", owner).param("bank", bank)
                .query((rs, row) -> List.of(json.readValue(rs.getString(1), TypedQuestion[].class))).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Question import preview is missing or expired"));
        return new Imported(banks.importQuestions(owner, bank, content));
    }

    @Scheduled(fixedDelay = 900_000, initialDelay = 900_000)
    public void cleanup() {
        jdbc.sql("delete from question_imports where expires_at <= now()").update();
    }

    private static TypedQuestion question(CSVRecord row) {
        if (!row.isConsistent()) {
            throw new BusinessRuleException("Row has the wrong number of columns");
        }
        var type = switch (row.get("type").strip()) {
            case "SINGLE_CHOICE" -> TypedQuestion.Type.SINGLE_CHOICE;
            case "TRUE_FALSE" -> TypedQuestion.Type.TRUE_FALSE;
            default -> throw new BusinessRuleException("CSV supports SINGLE_CHOICE and TRUE_FALSE questions");
        };
        int count = type == TypedQuestion.Type.TRUE_FALSE ? 2 : 4;
        int correct = integer(row.get("correct"), "Correct option");
        int points = integer(row.get("points"), "Points");
        if (correct < 1 || correct > count) {
            throw new BusinessRuleException("Correct option must be a valid option number");
        }
        if (count == 2 && (!row.get("option3").isBlank() || !row.get("option4").isBlank())) {
            throw new BusinessRuleException("True/false rows must leave options three and four blank");
        }
        var options = IntStream.rangeClosed(1, count)
                .mapToObj(index -> new QuizDtos.OptionInput(row.get("option" + index), index == correct)).toList();
        return TypedScoring.validate(new TypedQuestion(type, row.get("text"), points, null, row.get("explanation"), options,
                null, null, null, null, null, null, null, null, null));
    }

    private static int integer(String value, String field) {
        try {
            return Integer.parseInt(value.strip());
        } catch (NumberFormatException error) {
            throw new BusinessRuleException(field + " must be an integer");
        }
    }
}
