package com.quizapp.backend.controller;

import com.quizapp.backend.payloads.ApiResponse;
import com.quizapp.backend.payloads.ResponseDto;
import com.quizapp.backend.service.ProductModeration;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.Locale;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ModerationController {
    private final ProductModeration moderation;

    @PostMapping("/discover/quizzes/{id}/reports")
    public ResponseDto<Void> report(Principal learner, @PathVariable UUID id, @Valid @RequestBody ProductModeration.Report input) {
        moderation.report(UUID.fromString(learner.getName()), id, input);
        return ApiResponse.success(null);
    }

    @GetMapping("/admin/overview")
    public ResponseDto<ProductModeration.Overview> overview() {
        return ApiResponse.success(moderation.overview());
    }

    @GetMapping("/admin/{kind:quizzes|users|reports}")
    public ResponseDto<?> list(@PathVariable String kind, @RequestParam(defaultValue = "") @Size(max = 100) String q,
            @RequestParam(defaultValue = "0") @Min(0) int page, @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.success(moderation.list(ProductModeration.Collection.valueOf(kind.toUpperCase(Locale.ROOT)), q, page, size));
    }

    @PatchMapping("/admin/quizzes/{id}/moderation")
    public ResponseDto<Void> moderate(Principal admin, @PathVariable UUID id, @Valid @RequestBody ProductModeration.Moderate input) {
        moderation.moderate(UUID.fromString(admin.getName()), id, input);
        return ApiResponse.success(null);
    }

    @PatchMapping("/admin/users/{id}/status")
    public ResponseDto<ProductModeration.Entry> accountStatus(Principal admin, @PathVariable UUID id,
            @Valid @RequestBody ProductModeration.AccountAction input) {
        return ApiResponse.success(moderation.accountStatus(UUID.fromString(admin.getName()), id, input));
    }

    @PatchMapping("/admin/reports/{id}")
    public ResponseDto<Void> resolve(Principal admin, @PathVariable UUID id, @Valid @RequestBody ProductModeration.Resolve input) {
        moderation.resolve(UUID.fromString(admin.getName()), id, input);
        return ApiResponse.success(null);
    }
}
