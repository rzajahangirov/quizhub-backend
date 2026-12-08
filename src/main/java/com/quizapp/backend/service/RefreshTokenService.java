package com.quizapp.backend.service;

import com.quizapp.backend.entity.Teacher;

import java.time.Instant;

public interface RefreshTokenService {
    Issued issue(Teacher teacher);
    Issued rotate(String token);
    void revoke(String token);
    void removeExpired();

    record Issued(Teacher teacher, String token, Instant expiresAt) {
    }
}
