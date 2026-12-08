package com.quizapp.backend.controller;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;

import com.quizapp.backend.dtos.analytics.AnalyticsDtos;
import com.quizapp.backend.payloads.ApiResponse;
import com.quizapp.backend.payloads.ResponseDto;
import com.quizapp.backend.service.AnalyticsService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.UUID;

@RestController
@SecurityRequirement(name = "bearerAuth")
@RequestMapping("/api/v1/quizzes/{id}")
@RequiredArgsConstructor
public class AnalyticsController {
    private final AnalyticsService analytics;

    @GetMapping("/results")
    public ResponseEntity<ResponseDto<AnalyticsDtos.Results>> results(Principal principal, @PathVariable UUID id,
            @RequestParam(required = false) UUID versionId, @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(defaultValue = "score") String sort) {
        return ResponseEntity.ok(ApiResponse.success(
                analytics.results(UUID.fromString(principal.getName()), id, versionId, page, size, sort)));
    }

    @GetMapping("/stats")
    public ResponseEntity<ResponseDto<AnalyticsDtos.Stats>> stats(Principal principal, @PathVariable UUID id,
                                                                   @RequestParam(required = false) UUID versionId) {
        return ResponseEntity.ok(ApiResponse.success(
                analytics.stats(UUID.fromString(principal.getName()), id, versionId)));
    }

    @GetMapping(value = "/results.csv", produces = "text/csv")
    public ResponseEntity<byte[]> csv(Principal principal, @PathVariable UUID id,
                                      @RequestParam(required = false) UUID versionId) {
        String content = analytics.csv(UUID.fromString(principal.getName()), id, versionId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("quiz-" + id + "-results.csv").build().toString())
                .body(content.getBytes(StandardCharsets.UTF_8));
    }
}
