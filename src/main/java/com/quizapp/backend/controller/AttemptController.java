package com.quizapp.backend.controller;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;

import com.quizapp.backend.dtos.attempt.AttemptDtos;
import com.quizapp.backend.dtos.product.TypedQuestion;
import com.quizapp.backend.payloads.ApiResponse;
import com.quizapp.backend.payloads.ResponseDto;
import com.quizapp.backend.security.RateLimits;
import com.quizapp.backend.service.AttemptService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.UUID;

@RestController
@SecurityRequirement(name = "attemptBearer")
@RequestMapping("/api/v1/attempts/{id}")
@RequiredArgsConstructor
public class AttemptController {
    private final AttemptService attempts;
    private final RateLimits limits;

    @GetMapping
    public ResponseEntity<ResponseDto<AttemptDtos.Progress>> progress(Principal principal, @PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(attempts.progress(UUID.fromString(principal.getName()), id)));
    }

    @PutMapping("/answers/{questionId}")
    public ResponseEntity<ResponseDto<AttemptDtos.Saved>> save(Principal principal, @PathVariable UUID id,
            @PathVariable UUID questionId, @Valid @RequestBody TypedQuestion.Answer input) {
        UUID attemptIdentity = UUID.fromString(principal.getName());
        if (id.equals(attemptIdentity)) {
            limits.require(RateLimits.Policy.SAVE, attemptIdentity.toString());
        }
        return ResponseEntity.ok(ApiResponse.success(
                attempts.save(attemptIdentity, id, questionId, input)));
    }

    @PutMapping("/flags/{questionId}")
    public ResponseEntity<ResponseDto<Void>> flag(Principal principal, @PathVariable UUID id,
            @PathVariable UUID questionId, @Valid @RequestBody AttemptDtos.Flag input) {
        UUID identity = UUID.fromString(principal.getName());
        if (id.equals(identity)) {
            limits.require(RateLimits.Policy.SAVE, identity.toString());
        }
        attempts.flag(identity, id, questionId, input.flagged());
        return ResponseEntity.ok(ApiResponse.success(null));
    }

    @PostMapping("/submit")
    public ResponseEntity<ResponseDto<AttemptDtos.Result>> submit(Principal principal, @PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(attempts.submit(UUID.fromString(principal.getName()), id)));
    }

    @PostMapping("/abandon")
    public ResponseEntity<Void> abandon(Principal principal, @PathVariable UUID id) {
        attempts.abandon(UUID.fromString(principal.getName()), id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/result")
    public ResponseEntity<ResponseDto<AttemptDtos.Result>> result(Principal principal, @PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(attempts.result(UUID.fromString(principal.getName()), id)));
    }
}
