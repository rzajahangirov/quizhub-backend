package com.quizapp.backend.controller;

import com.quizapp.backend.dtos.product.TypedQuestion;
import com.quizapp.backend.dtos.quiz.QuizDtos;
import com.quizapp.backend.payloads.ApiResponse;
import com.quizapp.backend.payloads.PaginationPayload;
import com.quizapp.backend.payloads.ResponseDto;
import com.quizapp.backend.service.QuestionBanks;
import com.quizapp.backend.service.QuestionCsvImport;
import com.quizapp.backend.service.QuestionService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class QuestionBankController {
    private final QuestionBanks banks;
    private final QuestionService questions;
    private final QuestionCsvImport imports;

    @GetMapping("/question-banks")
    public ResponseDto<PaginationPayload<QuestionBanks.Bank>> list(Principal principal,
            @RequestParam(defaultValue = "") @Size(max = 100) String q, @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.success(banks.list(id(principal), q, page, size));
    }

    @PostMapping("/question-banks")
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseDto<QuestionBanks.Bank> create(Principal principal, @Valid @RequestBody QuestionBanks.Input input) {
        return ApiResponse.success(banks.create(id(principal), input));
    }

    @GetMapping("/question-banks/{id}")
    public ResponseDto<QuestionBanks.Bank> bank(Principal principal, @PathVariable UUID id) {
        return ApiResponse.success(banks.get(id(principal), id));
    }

    @PatchMapping("/question-banks/{id}")
    public ResponseDto<QuestionBanks.Bank> update(Principal principal, @PathVariable UUID id,
            @Valid @RequestBody QuestionBanks.Input input) {
        return ApiResponse.success(banks.update(id(principal), id, input));
    }

    @DeleteMapping("/question-banks/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void archive(Principal principal, @PathVariable UUID id) {
        banks.archive(id(principal), id);
    }

    @GetMapping("/question-banks/{id}/questions")
    public ResponseDto<PaginationPayload<QuestionBanks.Item>> items(Principal principal, @PathVariable UUID id,
            @RequestParam(defaultValue = "") @Size(max = 100) String q, @RequestParam(required = false) TypedQuestion.Type type,
            @RequestParam(defaultValue = "0") @Min(0) int page, @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.success(banks.items(id(principal), id, q, type == null ? "" : type.name(), page, size));
    }

    @PostMapping("/question-banks/{id}/questions")
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseDto<QuestionBanks.Item> add(Principal principal, @PathVariable UUID id,
            @RequestBody TypedQuestion input) {
        return ApiResponse.success(banks.add(id(principal), id, input));
    }

    @PutMapping("/question-banks/{id}/questions/{qid}")
    public ResponseDto<QuestionBanks.Item> edit(Principal principal, @PathVariable UUID id, @PathVariable UUID qid,
            @Valid @RequestBody QuestionBanks.Edit input) {
        return ApiResponse.success(banks.edit(id(principal), id, qid, input));
    }

    @DeleteMapping("/question-banks/{id}/questions/{qid}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(Principal principal, @PathVariable UUID id, @PathVariable UUID qid, @RequestParam @Min(0) int revision) {
        banks.delete(id(principal), id, qid, revision);
    }

    @PostMapping("/question-banks/{id}/questions/{qid}/copy")
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseDto<QuestionBanks.Item> copy(Principal principal, @PathVariable UUID id, @PathVariable UUID qid) {
        return ApiResponse.success(banks.copy(id(principal), id, qid));
    }

    @PostMapping("/question-banks/{id}/questions/bulk-copy")
    public ResponseDto<QuestionBanks.Copied> bulkCopy(Principal principal, @PathVariable UUID id,
            @Valid @RequestBody QuestionBanks.BulkCopy input) {
        return ApiResponse.success(banks.bulkCopy(id(principal), id, input));
    }

    @PostMapping(value = "/question-banks/{id}/import/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseDto<QuestionCsvImport.Preview> previewBank(Principal principal, @PathVariable UUID id,
            @RequestPart MultipartFile file) {
        return ApiResponse.success(imports.previewBank(id(principal), id, file));
    }

    @PostMapping("/question-banks/{id}/import")
    public ResponseDto<QuestionCsvImport.Imported> applyBank(Principal principal, @PathVariable UUID id,
            @Valid @RequestBody QuestionCsvImport.BankApply input) {
        return ApiResponse.success(imports.applyBank(id(principal), id, input));
    }

    @PostMapping("/quizzes/{id}/draft/questions/from-bank")
    public ResponseDto<QuizDtos.Version> apply(Principal principal, @PathVariable UUID id,
            @Valid @RequestBody QuizDtos.OrderQuestions input) {
        return ApiResponse.success(questions.copyFromBank(id(principal), id, input));
    }

    private static UUID id(Principal principal) {
        return UUID.fromString(principal.getName());
    }
}
