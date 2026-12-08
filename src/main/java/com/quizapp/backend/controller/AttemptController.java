package com.quizapp.backend.controller;

import com.quizapp.backend.dtos.attempt.AttemptDtos;
import com.quizapp.backend.payloads.ApiResponse;
import com.quizapp.backend.payloads.ResponseDto;
import com.quizapp.backend.service.AttemptService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/attempts/{id}")
@RequiredArgsConstructor
public class AttemptController {
    private final AttemptService attempts;

    @GetMapping
    public ResponseEntity<ResponseDto<AttemptDtos.Progress>> progress(Principal principal, @PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(attempts.progress(UUID.fromString(principal.getName()), id)));
    }

    @PutMapping("/answers/{questionId}")
    public ResponseEntity<ResponseDto<AttemptDtos.Saved>> save(Principal principal, @PathVariable UUID id,
            @PathVariable UUID questionId, @Valid @RequestBody AttemptDtos.Save input) {
        return ResponseEntity.ok(ApiResponse.success(
                attempts.save(UUID.fromString(principal.getName()), id, questionId, input.optionId())));
    }
}
