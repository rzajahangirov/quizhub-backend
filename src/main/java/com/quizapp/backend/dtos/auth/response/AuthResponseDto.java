package com.quizapp.backend.dtos.auth.response;

import com.quizapp.backend.dtos.user.response.UserResponseDto;

public record AuthResponseDto(String accessToken, String tokenType, long expiresIn, UserResponseDto user) {
}
