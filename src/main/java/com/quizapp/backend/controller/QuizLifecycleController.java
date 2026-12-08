package com.quizapp.backend.controller;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;

import com.quizapp.backend.dtos.quiz.QuizDtos;
import com.quizapp.backend.payloads.ApiResponse;
import com.quizapp.backend.payloads.ResponseDto;
import com.quizapp.backend.service.QuizVersionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;
import java.util.UUID;

@RestController
@SecurityRequirement(name = "bearerAuth")
@RequestMapping("/api/v1/quizzes/{id}")
@RequiredArgsConstructor
public class QuizLifecycleController {
    private final QuizVersionService versions;

    @PostMapping("/draft")
    public ResponseEntity<ResponseDto<QuizDtos.Version>> draft(Principal principal, @PathVariable UUID id) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(versions.draft(UUID.fromString(principal.getName()), id)));
    }

    @PostMapping("/publish")
    public ResponseEntity<ResponseDto<QuizDtos.Published>> publish(Principal principal, @PathVariable UUID id,
                                                                   @Valid @RequestBody QuizDtos.Revision input) {
        return ResponseEntity.ok(ApiResponse.success(
                versions.publish(UUID.fromString(principal.getName()), id, input.revision())));
    }

    @PostMapping("/copy")
    public ResponseEntity<ResponseDto<QuizDtos.Detail>> copy(Principal principal, @PathVariable UUID id,
            @RequestBody(required = false) QuizDtos.CopyQuiz input) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                versions.copy(UUID.fromString(principal.getName()), id, input == null ? null : input.versionId())));
    }

    @PostMapping("/archive")
    public ResponseEntity<ResponseDto<QuizDtos.Detail>> archive(Principal principal, @PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(versions.archive(UUID.fromString(principal.getName()), id)));
    }

    @GetMapping("/versions")
    public ResponseEntity<ResponseDto<List<QuizDtos.VersionSummary>>> history(Principal principal, @PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(versions.history(UUID.fromString(principal.getName()), id)));
    }
}
