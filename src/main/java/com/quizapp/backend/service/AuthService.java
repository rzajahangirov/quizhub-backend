package com.quizapp.backend.service;

import com.quizapp.backend.dtos.auth.request.LoginRequestDto;
import com.quizapp.backend.dtos.auth.request.RegisterRequestDto;
import com.quizapp.backend.dtos.auth.response.AuthResponseDto;
import com.quizapp.backend.dtos.user.response.UserResponseDto;

import java.time.Instant;
import java.util.UUID;

public interface AuthService {
    UserResponseDto register(RegisterRequestDto request);
    UserResponseDto registerStudent(RegisterRequestDto request);
    Session login(LoginRequestDto request);
    Session refresh(String token);
    void logout(String token);
    UserResponseDto profile(UUID teacherId);

    record Session(AuthResponseDto response, String cookieToken, Instant refreshExpiresAt) {
    }
}
