package com.quizapp.backend.service;

import com.quizapp.backend.dtos.attempt.AttemptDtos;

public interface PlayService {
    AttemptDtos.Preview preview(String code);
    AttemptDtos.Started start(String code, String playerName);
}
