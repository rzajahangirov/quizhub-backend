package com.quizapp.backend.service;

import com.quizapp.backend.dtos.auth.request.LoginRequestDto;
import com.quizapp.backend.dtos.auth.request.RegisterRequestDto;
import com.quizapp.backend.dtos.auth.response.AuthResponseDto;
import com.quizapp.backend.payloads.ResponseDto;

/**
 * Service interface for authentication operations.
 */
public interface AuthService {

    ResponseDto<AuthResponseDto> register(RegisterRequestDto request);

    ResponseDto<AuthResponseDto> login(LoginRequestDto request);
}
