package com.quizapp.backend.controller;

import com.quizapp.backend.dtos.product.LearnerDtos;
import com.quizapp.backend.dtos.product.QuizPolicy;
import com.quizapp.backend.payloads.ApiResponse;
import com.quizapp.backend.payloads.PaginationPayload;
import com.quizapp.backend.payloads.ResponseDto;
import com.quizapp.backend.repository.CatalogReader;
import com.quizapp.backend.service.LearnerService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/discover")
@RequiredArgsConstructor
public class CatalogController {
    private final CatalogReader catalog;
    private final LearnerService learners;

    @GetMapping("/quizzes")
    public ResponseEntity<ResponseDto<PaginationPayload<LearnerDtos.CatalogQuiz>>> quizzes(
            @RequestParam(defaultValue = "") @Size(max = 100) String q,
            @RequestParam(defaultValue = "") @Size(max = 100) String category,
            @RequestParam(required = false) QuizPolicy.Difficulty difficulty,
            @RequestParam(defaultValue = "") @Size(max = 8) String language,
            @RequestParam(defaultValue = "") @Size(max = 30) String tag,
            @RequestParam(required = false) QuizPolicy.Mode mode,
            @RequestParam(defaultValue = "newest") LearnerDtos.Sort sort,
            @RequestParam(required = false) CatalogReader.Duration duration,
            @RequestParam(required = false) com.quizapp.backend.dtos.product.TypedQuestion.Type questionType,
            @RequestParam(defaultValue = "0") @Min(0) int page, @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        var filter = new CatalogReader.Filter(q, category, difficulty == null ? "" : difficulty.name(), language,
                mode == null ? "" : mode.name(), tag, sort, duration, questionType == null ? "" : questionType.name());
        return ResponseEntity.ok(ApiResponse.success(catalog.list(filter, page, size)));
    }

    @GetMapping("/quizzes/{id}")
    public ResponseEntity<ResponseDto<LearnerDtos.CatalogQuiz>> quiz(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(learners.visibleQuiz(id)));
    }

    @GetMapping("/categories")
    public ResponseEntity<ResponseDto<List<String>>> categories() {
        return ResponseEntity.ok(ApiResponse.success(catalog.categories()));
    }

    @PutMapping("/quizzes/{id}/rating")
    public ResponseEntity<ResponseDto<LearnerDtos.Rating>> rate(Principal actor, @PathVariable UUID id,
            @Valid @RequestBody LearnerDtos.Rating input) {
        return ResponseEntity.ok(ApiResponse.success(learners.rate(UUID.fromString(actor.getName()), id, input)));
    }
}
