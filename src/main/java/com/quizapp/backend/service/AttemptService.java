package com.quizapp.backend.service;

import com.quizapp.backend.dtos.attempt.AttemptDtos;
import com.quizapp.backend.dtos.product.LearnerDtos;
import com.quizapp.backend.dtos.product.TypedQuestion;

import java.util.UUID;

public interface AttemptService {
    AttemptDtos.Progress progress(UUID identity, UUID attemptId);
    AttemptDtos.Saved save(UUID identity, UUID attemptId, UUID questionId, UUID optionId);
    AttemptDtos.Saved save(UUID identity, UUID attemptId, UUID questionId, TypedQuestion.Answer input);
    void flag(UUID identity, UUID attemptId, UUID questionId, boolean flagged);
    AttemptDtos.Result submit(UUID identity, UUID attemptId);
    AttemptDtos.Result result(UUID identity, UUID attemptId);
    void abandon(UUID identity, UUID attemptId);
    LearnerDtos.Resume resumeStudent(UUID student, UUID id);
    AttemptDtos.Result studentResult(UUID student, UUID id);
    int expireDue();
}
