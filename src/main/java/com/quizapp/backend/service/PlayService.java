package com.quizapp.backend.service;

import com.quizapp.backend.dtos.attempt.AttemptDtos;

import java.util.UUID;

public interface PlayService {
    AttemptDtos.Preview preview(String code);
    AttemptDtos.Started start(String code, String playerName);
    AttemptDtos.Started start(String code, String playerName, String accessPassword);
    AttemptDtos.Started startStudent(String code, UUID studentId, String accessPassword);
}
