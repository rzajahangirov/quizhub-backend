package com.quizapp.backend.controller;

import com.quizapp.backend.payloads.ApiResponse;
import com.quizapp.backend.payloads.ResponseDto;
import com.quizapp.backend.service.Achievements;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/students/me/achievements")
@RequiredArgsConstructor
public class AchievementController {
    private final Achievements achievements;

    @GetMapping
    public ResponseDto<List<Achievements.Award>> list(Principal principal) {
        return ApiResponse.success(achievements.list(UUID.fromString(principal.getName())));
    }
}
