package com.quizapp.backend.controller;

import com.quizapp.backend.dtos.attempt.AttemptDtos;
import com.quizapp.backend.payloads.ApiResponse;
import com.quizapp.backend.payloads.ResponseDto;
import com.quizapp.backend.service.PlayService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/play/{code}")
@RequiredArgsConstructor
public class PlayController {
    private final PlayService play;

    @GetMapping
    public ResponseEntity<ResponseDto<AttemptDtos.Preview>> preview(@PathVariable String code) {
        return ResponseEntity.ok(ApiResponse.success(play.preview(code)));
    }

    @PostMapping("/start")
    public ResponseEntity<ResponseDto<AttemptDtos.Started>> start(@PathVariable String code,
                                                                   @Valid @RequestBody AttemptDtos.Start input) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(play.start(code, input.playerName())));
    }
}
