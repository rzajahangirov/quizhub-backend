package com.quizapp.backend.controller;

import com.quizapp.backend.dtos.product.QuizPolicy;
import com.quizapp.backend.dtos.product.TypedQuestion;
import com.quizapp.backend.payloads.ApiError;
import com.quizapp.backend.payloads.ApiResponse;
import com.quizapp.backend.payloads.ResponseDto;
import com.quizapp.backend.service.AiAuthoring;
import com.quizapp.backend.service.AiAdvice;
import com.quizapp.backend.service.AiDocumentText;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/ai")
@RequiredArgsConstructor
public class AiAuthoringController {
    private final AiAuthoring ai;
    private final AiAdvice advice;

    @GetMapping("/capabilities")
    public ResponseDto<AiAuthoring.Capabilities> capabilities() {
        return ApiResponse.success(ai.capabilities());
    }

    @PostMapping("/jobs")
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseDto<AiAuthoring.Job> topic(Principal owner, @Valid @RequestBody AiAuthoring.Request input) {
        return ApiResponse.success(ai.generate(id(owner), input, null));
    }

    @PostMapping("/documents/preview")
    public ResponseDto<Map<String, String>> preview(@RequestParam MultipartFile file) {
        return ApiResponse.success(Map.of("text", AiDocumentText.read(file)));
    }

    @PostMapping("/jobs/from-document")
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseDto<AiAuthoring.Job> document(Principal owner, @RequestParam MultipartFile file,
            @RequestParam(defaultValue = "") @Size(max = 300) String topic, @RequestParam @Min(1) @Max(20) int count,
            @RequestParam @Pattern(regexp = "AZ|EN") String language, @RequestParam QuizPolicy.Difficulty difficulty,
            @RequestParam TypedQuestion.Type type) {
        return ApiResponse.success(ai.document(id(owner), new AiAuthoring.Request(topic, count, language, difficulty, List.of(type), null), file));
    }

    @GetMapping("/jobs/{id}")
    public ResponseDto<AiAuthoring.Job> job(Principal owner, @PathVariable UUID id) {
        return ApiResponse.success(ai.job(id(owner), id));
    }

    @PostMapping("/jobs/{id}/cancel")
    public ResponseDto<AiAuthoring.Job> cancel(Principal owner, @PathVariable UUID id) {
        return ApiResponse.success(ai.cancel(id(owner), id));
    }

    @PostMapping("/advice/analytics")
    public ResponseDto<AiAdvice.Result> analytics(Principal owner, @Valid @RequestBody AiAdvice.AnalyticsRequest input) {
        return ApiResponse.success(advice.analytics(id(owner), input));
    }

    @PostMapping("/advice/grading")
    public ResponseDto<AiAdvice.Result> grading(Principal owner, @Valid @RequestBody AiAdvice.GradingRequest input) {
        return ApiResponse.success(advice.grading(id(owner), input));
    }

    @PostMapping(value = "/advice/analytics", params = "async=true")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ResponseDto<AiAuthoring.AdviceJob> queueAnalytics(Principal owner, @Valid @RequestBody AiAdvice.AnalyticsRequest input) {
        UUID teacher = id(owner);
        return ApiResponse.success(ai.advise(teacher, advice.prepareAnalytics(teacher, input)));
    }

    @PostMapping(value = "/advice/grading", params = "async=true")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ResponseDto<AiAuthoring.AdviceJob> queueGrading(Principal owner, @Valid @RequestBody AiAdvice.GradingRequest input) {
        UUID teacher = id(owner);
        return ApiResponse.success(ai.advise(teacher, advice.prepareGrading(teacher, input)));
    }

    @GetMapping("/advice/jobs/{id}")
    public ResponseDto<AiAuthoring.AdviceJob> adviceJob(Principal owner, @PathVariable UUID id) {
        return ApiResponse.success(ai.adviceJob(id(owner), id));
    }

    @ExceptionHandler(AiAdvice.ProviderFailure.class)
    public ResponseEntity<ApiError> providerFailed() {
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(ApiError.of("AI_PROVIDER_FAILED", "AI advice is temporarily unavailable"));
    }

    @ExceptionHandler(AiAuthoring.Unavailable.class)
    public ResponseEntity<ApiError> unavailable() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ApiError.of("AI_NOT_CONFIGURED", "AI is not configured"));
    }

    private static UUID id(Principal user) {
        return UUID.fromString(user.getName());
    }
}
