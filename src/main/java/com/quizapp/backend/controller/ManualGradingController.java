package com.quizapp.backend.controller;

import com.quizapp.backend.payloads.ApiResponse;
import com.quizapp.backend.payloads.PaginationPayload;
import com.quizapp.backend.payloads.ResponseDto;
import com.quizapp.backend.service.ManualGradingService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/teacher/grading")
@RequiredArgsConstructor
public class ManualGradingController {
    private final ManualGradingService grading;

    @GetMapping
    public ResponseDto<PaginationPayload<ManualGradingService.GradeItem>> list(Principal principal,
            @RequestParam(defaultValue = "PENDING") String status, @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.success(grading.list(UUID.fromString(principal.getName()), status, page, size));
    }

    @PutMapping("/answers/{id}")
    public ResponseDto<Void> apply(Principal principal, @PathVariable UUID id,
            @Valid @RequestBody ManualGradingService.GradeInput input) {
        grading.apply(UUID.fromString(principal.getName()), id, input);
        return ApiResponse.success(null);
    }
}
