package com.quizapp.backend.controller;

import com.quizapp.backend.payloads.ApiResponse;
import com.quizapp.backend.payloads.ResponseDto;
import com.quizapp.backend.service.IntegrityEvents;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class IntegrityController {
    private final IntegrityEvents events;

    @PostMapping("/attempts/{id}/events")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void record(Principal actor, @PathVariable UUID id, @Valid @RequestBody IntegrityEvents.Input input) {
        events.record(UUID.fromString(actor.getName()), id, input);
    }

    @PostMapping("/attempts/{id}/presence")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void presence(Principal actor, @PathVariable UUID id, @Valid @RequestBody IntegrityEvents.Presence input) {
        events.heartbeat(UUID.fromString(actor.getName()), id, input);
    }

    @GetMapping("/quizzes/{quiz}/attempts/{id}/events")
    public ResponseDto<List<IntegrityEvents.Event>> timeline(Principal actor, @PathVariable UUID quiz, @PathVariable UUID id) {
        return ApiResponse.success(events.timeline(UUID.fromString(actor.getName()), quiz, id));
    }
}
