package com.quizapp.backend.dtos.user.response;

import com.quizapp.backend.enums.UserRole;

import java.util.UUID;

public record UserResponseDto(UUID id, String name, String email, UserRole role) {
}
