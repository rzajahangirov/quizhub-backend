package com.quizapp.backend.controller;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;

import com.quizapp.backend.dtos.quiz.QuizDtos;
import com.quizapp.backend.payloads.ApiResponse;
import com.quizapp.backend.payloads.ResponseDto;
import com.quizapp.backend.service.QuestionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.util.UUID;

@RestController
@SecurityRequirement(name = "bearerAuth")
@RequestMapping("/api/v1/quizzes/{id}/draft")
@RequiredArgsConstructor
public class DraftQuestionController {
    private final QuestionService questions;

    @PostMapping("/questions")
    public ResponseEntity<ResponseDto<QuizDtos.QuestionChange>> create(Principal principal, @PathVariable UUID id,
                                                                        @Valid @RequestBody QuizDtos.QuestionInput input) {
        var result = questions.create(UUID.fromString(principal.getName()), id, input);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(result));
    }

    @PutMapping("/questions/{questionId}")
    public ResponseEntity<ResponseDto<QuizDtos.QuestionChange>> update(Principal principal, @PathVariable UUID id,
            @PathVariable UUID questionId, @Valid @RequestBody QuizDtos.QuestionInput input) {
        return ResponseEntity.ok(ApiResponse.success(
                questions.update(UUID.fromString(principal.getName()), id, questionId, input)));
    }

    @DeleteMapping("/questions/{questionId}")
    public ResponseEntity<Void> delete(Principal principal, @PathVariable UUID id, @PathVariable UUID questionId,
                                       @RequestHeader(HttpHeaders.IF_MATCH) String revision) {
        questions.delete(UUID.fromString(principal.getName()), id, questionId, parseRevision(revision));
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/question-order")
    public ResponseEntity<ResponseDto<QuizDtos.Version>> reorder(Principal principal, @PathVariable UUID id,
                                                                 @Valid @RequestBody QuizDtos.OrderQuestions input) {
        return ResponseEntity.ok(ApiResponse.success(questions.reorder(UUID.fromString(principal.getName()), id, input)));
    }

    private static int parseRevision(String value) {
        try {
            String candidate = value.strip();
            if (candidate.startsWith("\"") && candidate.endsWith("\"") && candidate.length() > 2) {
                candidate = candidate.substring(1, candidate.length() - 1);
            }
            int revision = Integer.parseInt(candidate);
            if (revision >= 0) {
                return revision;
            }
        } catch (NumberFormatException ignored) {
            // Invalid revision headers are handled as malformed input.
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "If-Match must contain the draft revision");
    }
}
