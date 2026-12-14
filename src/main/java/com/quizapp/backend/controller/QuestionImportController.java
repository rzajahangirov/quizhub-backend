package com.quizapp.backend.controller;

import com.quizapp.backend.dtos.quiz.QuizDtos;
import com.quizapp.backend.payloads.ApiResponse;
import com.quizapp.backend.payloads.ResponseDto;
import com.quizapp.backend.service.QuestionCsvImport;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.security.Principal;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/quizzes")
@RequiredArgsConstructor
public class QuestionImportController {
    private final QuestionCsvImport imports;

    @GetMapping("/import/template.csv")
    public ResponseEntity<String> template() {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=quizhub-questions.csv").body(QuestionCsvImport.TEMPLATE);
    }

    @PostMapping("/{id}/draft/import/preview")
    public ResponseDto<QuestionCsvImport.Preview> preview(Principal user, @PathVariable UUID id, @RequestParam MultipartFile file) {
        return ApiResponse.success(imports.preview(UUID.fromString(user.getName()), id, file));
    }

    @PostMapping("/{id}/draft/import")
    public ResponseDto<QuizDtos.Version> apply(Principal user, @PathVariable UUID id, @Valid @RequestBody QuestionCsvImport.Apply input) {
        return ApiResponse.success(imports.apply(UUID.fromString(user.getName()), id, input));
    }
}
