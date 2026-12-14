package com.quizapp.backend.service;

import com.quizapp.backend.dtos.attempt.AttemptDtos;

import com.quizapp.backend.entity.QuizVersion;
import java.time.Instant;
import java.util.UUID;

public interface PlayService {
    AttemptDtos.Preview preview(String code);
    AttemptDtos.Started start(String code, String playerName);
    AttemptDtos.Started start(String code, String playerName, String accessPassword);
    AttemptDtos.Started startAssigned(QuizVersion version, UUID studentId, UUID assignmentId, Instant cutoff);
    AttemptDtos.Started startStudent(String code, UUID studentId, String accessPassword);
}
