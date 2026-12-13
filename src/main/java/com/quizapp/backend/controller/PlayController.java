package com.quizapp.backend.controller;

import com.quizapp.backend.dtos.attempt.AttemptDtos;
import com.quizapp.backend.dtos.analytics.AnalyticsDtos;
import com.quizapp.backend.payloads.ApiResponse;
import com.quizapp.backend.payloads.ResponseDto;
import com.quizapp.backend.service.PlayService;
import com.quizapp.backend.service.AnalyticsService;
import com.quizapp.backend.security.RateLimits;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/play/{code}")
@RequiredArgsConstructor
public class PlayController {
    private final PlayService play;
    private final AnalyticsService analytics;
    private final RateLimits limits;

    @GetMapping
    public ResponseEntity<ResponseDto<AttemptDtos.Preview>> preview(@PathVariable String code) {
        return ResponseEntity.ok(ApiResponse.success(play.preview(code)));
    }

    @GetMapping("/leaderboard")
    public ResponseEntity<ResponseDto<List<AnalyticsDtos.LeaderboardEntry>>> leaderboard(@PathVariable String code) {
        return ResponseEntity.ok(ApiResponse.success(analytics.leaderboard(code)));
    }

    @PostMapping("/start")
    public ResponseEntity<ResponseDto<AttemptDtos.Started>> start(@PathVariable String code,
                                                                   @Valid @RequestBody AttemptDtos.Start input,
                                                                   HttpServletRequest request) {
        limits.require(RateLimits.Policy.START, request.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(play.start(code, input.playerName(), input.accessPassword())));
    }
}
