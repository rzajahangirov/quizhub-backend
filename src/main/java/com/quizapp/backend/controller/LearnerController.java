package com.quizapp.backend.controller;

import com.quizapp.backend.dtos.attempt.AttemptDtos;
import com.quizapp.backend.dtos.auth.request.RegisterRequestDto;
import com.quizapp.backend.dtos.product.LearnerDtos;
import com.quizapp.backend.dtos.product.QuizPolicy;
import com.quizapp.backend.dtos.user.response.UserResponseDto;
import com.quizapp.backend.enums.AttemptStatus;
import com.quizapp.backend.payloads.ApiResponse;
import com.quizapp.backend.payloads.PaginationPayload;
import com.quizapp.backend.payloads.ResponseDto;
import com.quizapp.backend.repository.CatalogReader;
import com.quizapp.backend.security.RateLimits;
import com.quizapp.backend.service.AttemptService;
import com.quizapp.backend.service.LearnerService;
import com.quizapp.backend.service.PlayService;
import jakarta.servlet.http.HttpServletRequest;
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
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class LearnerController {
    private static final String ME = "/students/me";
    private final LearnerService learners;
    private final CatalogReader catalog;
    private final PlayService play;
    private final AttemptService attempts;
    private final RateLimits limits;

    @PostMapping("/auth/register/student")
    public ResponseEntity<ResponseDto<UserResponseDto>> register(@Valid @RequestBody RegisterRequestDto input) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(learners.register(input)));
    }

    @GetMapping(ME + "/profile")
    public ResponseEntity<ResponseDto<LearnerDtos.Profile>> profile(Principal actor) {
        return ResponseEntity.ok(ApiResponse.success(learners.profile(id(actor))));
    }

    @PatchMapping(ME + "/profile")
    public ResponseEntity<ResponseDto<LearnerDtos.Profile>> update(Principal actor, @Valid @RequestBody LearnerDtos.Profile input) {
        return ResponseEntity.ok(ApiResponse.success(learners.update(id(actor), input)));
    }

    @GetMapping(ME + "/dashboard")
    public ResponseEntity<ResponseDto<LearnerDtos.Dashboard>> dashboard(Principal actor) {
        return ResponseEntity.ok(ApiResponse.success(learners.dashboard(id(actor))));
    }

    @GetMapping(ME + "/progress")
    public ResponseEntity<ResponseDto<LearnerDtos.Progress>> progress(Principal actor,
            @RequestParam(defaultValue = "30") int days, @RequestParam(required = false) QuizPolicy.Mode mode,
            @RequestParam(defaultValue = "") @Size(max = 100) String category) {
        return ResponseEntity.ok(ApiResponse.success(learners.progress(id(actor), days, mode, category)));
    }

    @GetMapping(ME + "/attempts")
    public ResponseEntity<ResponseDto<PaginationPayload<LearnerDtos.AttemptSummary>>> history(Principal actor,
            @RequestParam(required = false) QuizPolicy.Mode mode, @RequestParam(required = false) AttemptStatus status,
            @RequestParam(required = false) UUID classroomId, @RequestParam(required = false) UUID assignmentId,
            @RequestParam(defaultValue = "0") @Min(0) int page, @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok(ApiResponse.success(learners.history(id(actor), mode, status, classroomId, assignmentId, page, size)));
    }

    @GetMapping(ME + "/history-filters")
    public ResponseDto<LearnerDtos.HistoryFilters> historyFilters(Principal actor) {
        return ApiResponse.success(learners.historyFilters(id(actor)));
    }

    @GetMapping(ME + "/records")
    public ResponseDto<PaginationPayload<LearnerDtos.PersonalRecord>> records(Principal actor,
            @RequestParam(defaultValue = "0") @Min(0) int page, @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.success(learners.records(id(actor), page, size));
    }

    @PostMapping(ME + "/play/{code}/start")
    public ResponseEntity<ResponseDto<AttemptDtos.Started>> start(Principal actor, @PathVariable String code,
            @Valid @RequestBody(required = false) LearnerDtos.Start input, HttpServletRequest request) {
        limits.require(RateLimits.Policy.START, request.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                play.startStudent(code, id(actor), input == null ? null : input.accessPassword())));
    }

    @PostMapping(ME + "/attempts/{id}/resume")
    public ResponseEntity<ResponseDto<LearnerDtos.Resume>> resume(Principal actor, @PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(attempts.resumeStudent(id(actor), id)));
    }

    @GetMapping(ME + "/attempts/{id}/result")
    public ResponseEntity<ResponseDto<AttemptDtos.Result>> result(Principal actor, @PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(attempts.studentResult(id(actor), id)));
    }

    @GetMapping(ME + "/bookmarks")
    public ResponseEntity<ResponseDto<PaginationPayload<LearnerDtos.CatalogQuiz>>> bookmarks(Principal actor,
            @RequestParam(defaultValue = "0") @Min(0) int page, @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok(ApiResponse.success(catalog.bookmarks(id(actor), page, size)));
    }

    @PutMapping(ME + "/bookmarks/{quizId}")
    public ResponseEntity<Void> bookmark(Principal actor, @PathVariable UUID quizId) {
        learners.bookmark(id(actor), quizId, true);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping(ME + "/bookmarks/{quizId}")
    public ResponseEntity<Void> removeBookmark(Principal actor, @PathVariable UUID quizId) {
        learners.bookmark(id(actor), quizId, false);
        return ResponseEntity.noContent().build();
    }

    private static UUID id(Principal actor) {
        return UUID.fromString(actor.getName());
    }
}
