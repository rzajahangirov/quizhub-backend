package com.quizapp.backend.controller;

import com.quizapp.backend.dtos.auth.request.LoginRequestDto;
import com.quizapp.backend.dtos.auth.request.RegisterRequestDto;
import com.quizapp.backend.dtos.auth.response.AuthResponseDto;
import com.quizapp.backend.dtos.user.response.UserResponseDto;
import com.quizapp.backend.payloads.ApiResponse;
import com.quizapp.backend.payloads.ResponseDto;
import com.quizapp.backend.security.RefreshCookies;
import com.quizapp.backend.security.RateLimits;
import com.quizapp.backend.service.AuthService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {
    private final AuthService auth;
    private final RefreshCookies cookies;
    private final RateLimits limits;

    @PostMapping(value = "/register", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ResponseDto<UserResponseDto>> register(@Valid @RequestBody RegisterRequestDto request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(auth.register(request)));
    }

    @PostMapping(value = "/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ResponseDto<AuthResponseDto>> login(@Valid @RequestBody LoginRequestDto request,
                                                              HttpServletRequest httpRequest) {
        limits.require(RateLimits.Policy.LOGIN, httpRequest.getRemoteAddr());
        return session(auth.login(request));
    }

    @PostMapping("/refresh")
    @SecurityRequirement(name = "refreshCookie")
    public ResponseEntity<ResponseDto<AuthResponseDto>> refresh(
            @RequestHeader(name = HttpHeaders.ORIGIN, required = false) String origin,
            @CookieValue(name = RefreshCookies.NAME, required = false) String token) {
        cookies.requireTrustedOrigin(origin);
        return session(auth.refresh(token));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @RequestHeader(name = HttpHeaders.ORIGIN, required = false) String origin,
            @CookieValue(name = RefreshCookies.NAME, required = false) String token) {
        cookies.requireTrustedOrigin(origin);
        auth.logout(token);
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookies.clear().toString()).build();
    }

    @GetMapping("/me")
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<ResponseDto<UserResponseDto>> me(Principal principal) {
        return ResponseEntity.ok(ApiResponse.success(auth.profile(UUID.fromString(principal.getName()))));
    }

    private ResponseEntity<ResponseDto<AuthResponseDto>> session(AuthService.Session session) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, cookies.session(session.cookieToken(), session.refreshExpiresAt()).toString())
                .body(ApiResponse.success(session.response()));
    }
}
