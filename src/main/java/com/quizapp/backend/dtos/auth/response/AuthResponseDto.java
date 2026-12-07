package com.quizapp.backend.dtos.auth.response;

import com.quizapp.backend.dtos.user.response.UserResponseDto;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Response DTO for authentication operations (register/login).
 * Contains the JWT token and authenticated user information.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AuthResponseDto {

    private String token;

    @Builder.Default
    private String tokenType = "Bearer";

    private UserResponseDto user;
}
