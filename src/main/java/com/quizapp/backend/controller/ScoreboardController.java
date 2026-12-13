package com.quizapp.backend.controller;

import com.quizapp.backend.payloads.ApiResponse;
import com.quizapp.backend.payloads.ResponseDto;
import com.quizapp.backend.service.Scoreboards;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/leaderboards/global")
@RequiredArgsConstructor
public class ScoreboardController {
    private final Scoreboards scores;

    @GetMapping
    public ResponseDto<Scoreboards.Board> board(@RequestParam(defaultValue = "RANK_POINTS") Scoreboards.Metric metric,
            @RequestParam(defaultValue = "ALL_TIME") Scoreboards.Period period, @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.success(scores.board(metric, period, page, size));
    }

    @GetMapping("/me")
    public ResponseDto<Scoreboards.Own> own(Principal principal, @RequestParam(defaultValue = "RANK_POINTS") Scoreboards.Metric metric,
            @RequestParam(defaultValue = "ALL_TIME") Scoreboards.Period period) {
        return ApiResponse.success(scores.own(UUID.fromString(principal.getName()), metric, period));
    }
}
