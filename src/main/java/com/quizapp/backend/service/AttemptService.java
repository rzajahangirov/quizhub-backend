package com.quizapp.backend.service;

import com.quizapp.backend.dtos.attempt.AttemptDtos;

import java.util.UUID;

public interface AttemptService {
    AttemptDtos.Progress progress(UUID identity, UUID attemptId);
    AttemptDtos.Saved save(UUID identity, UUID attemptId, UUID questionId, UUID optionId);
}
