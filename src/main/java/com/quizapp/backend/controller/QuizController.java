package com.quizapp.backend.controller;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;

import com.quizapp.backend.dtos.quiz.QuizDtos;
import com.quizapp.backend.enums.QuizStatus;
import com.quizapp.backend.payloads.ApiResponse;
import com.quizapp.backend.payloads.PaginationPayload;
import com.quizapp.backend.payloads.ResponseDto;
import com.quizapp.backend.service.QuizService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.UUID;

@RestController
@SecurityRequirement(name = "bearerAuth")
@RequestMapping("/api/v1/quizzes")
@RequiredArgsConstructor
public class QuizController {
    private final QuizService quizzes;

    @GetMapping
    public ResponseEntity<ResponseDto<PaginationPayload<QuizDtos.Summary>>> list(
            Principal principal, @RequestParam(required = false) @Size(max = 100) String q,
            @RequestParam(required = false) QuizStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        var result = quizzes.list(UUID.fromString(principal.getName()), q, status, page, size);
        var payload = PaginationPayload.<QuizDtos.Summary>builder().content(result.getContent())
                .pageNumber(result.getNumber()).pageSize(result.getSize()).totalElements(result.getTotalElements())
                .totalPages(result.getTotalPages()).last(result.isLast()).build();
        return ResponseEntity.ok(ApiResponse.success(payload));
    }

    @PostMapping
    public ResponseEntity<ResponseDto<QuizDtos.Detail>> create(Principal principal,
                                                               @Valid @RequestBody QuizDtos.CreateQuiz input) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(quizzes.create(UUID.fromString(principal.getName()), input)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ResponseDto<QuizDtos.Detail>> get(Principal principal, @PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(quizzes.get(UUID.fromString(principal.getName()), id)));
    }

    @PatchMapping("/{id}/draft")
    public ResponseEntity<ResponseDto<QuizDtos.Version>> patch(Principal principal, @PathVariable UUID id,
                                                               @Valid @RequestBody QuizDtos.PatchDraft input) {
        return ResponseEntity.ok(ApiResponse.success(quizzes.patch(UUID.fromString(principal.getName()), id, input)));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(Principal principal, @PathVariable UUID id) {
        quizzes.delete(UUID.fromString(principal.getName()), id);
        return ResponseEntity.noContent().build();
    }
}
