package com.quizapp.backend.controller;

import com.quizapp.backend.payloads.ApiResponse;
import com.quizapp.backend.payloads.ResponseDto;
import com.quizapp.backend.service.Notifications;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
public class NotificationController {
    private final Notifications notifications;

    @GetMapping
    public ResponseDto<Notifications.Inbox> list(Principal user, @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.success(notifications.list(UUID.fromString(user.getName()), page, size));
    }

    @PatchMapping("/{id}/read")
    public ResponseDto<Void> read(Principal user, @PathVariable UUID id) {
        notifications.read(UUID.fromString(user.getName()), id);
        return ApiResponse.success(null);
    }

    @PostMapping("/read-all")
    public ResponseDto<Void> readAll(Principal user) {
        notifications.readAll(UUID.fromString(user.getName()));
        return ApiResponse.success(null);
    }
}
