package com.quizapp.backend.service.impl;

import com.quizapp.backend.dtos.auth.request.LoginRequestDto;
import com.quizapp.backend.dtos.auth.request.RegisterRequestDto;
import com.quizapp.backend.dtos.auth.response.AuthResponseDto;
import com.quizapp.backend.dtos.user.response.UserResponseDto;
import com.quizapp.backend.entity.Teacher;
import com.quizapp.backend.enums.UserRole;
import com.quizapp.backend.exception.BusinessRuleException;
import com.quizapp.backend.exception.DuplicateResourceException;
import com.quizapp.backend.exception.InvalidCredentialsException;
import com.quizapp.backend.exception.ResourceNotFoundException;
import com.quizapp.backend.repository.TeacherRepository;
import com.quizapp.backend.security.JwtService;
import com.quizapp.backend.service.AuthService;
import com.quizapp.backend.service.RefreshTokenService;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;

@Service
public class AuthServiceImpl implements AuthService {
    private final TeacherRepository teachers;
    private final PasswordEncoder passwords;
    private final JwtService jwt;
    private final RefreshTokenService refreshTokens;
    private final String missingAccountHash;

    public AuthServiceImpl(TeacherRepository teachers, PasswordEncoder passwords,
                           JwtService jwt, RefreshTokenService refreshTokens) {
        this.teachers = teachers;
        this.passwords = passwords;
        this.jwt = jwt;
        this.refreshTokens = refreshTokens;
        this.missingAccountHash = passwords.encode(UUID.randomUUID().toString());
    }

    @Override
    @Transactional
    public UserResponseDto register(RegisterRequestDto request) {
        return registerAccount(request, UserRole.TEACHER);
    }

    @Override
    @Transactional
    public UserResponseDto registerStudent(RegisterRequestDto request) {
        return registerAccount(request, UserRole.STUDENT);
    }

    private UserResponseDto registerAccount(RegisterRequestDto request, UserRole role) {
        int bytes = passwordBytes(request.password());
        if (bytes < 12 || bytes > 72) {
            throw new BusinessRuleException("Password must be between 12 and 72 UTF-8 bytes");
        }
        String email = normalizeEmail(request.email());
        if (teachers.existsByEmail(email)) {
            throw duplicateEmail();
        }
        var teacher = new Teacher();
        teacher.setName(request.name());
        teacher.setEmail(email);
        teacher.setRole(role);
        teacher.setPasswordHash(passwords.encode(request.password()));
        try {
            return user(teachers.saveAndFlush(teacher));
        } catch (DataIntegrityViolationException failure) {
            if (failure.getCause() instanceof ConstraintViolationException constraint
                    && "uq_users_email".equals(constraint.getConstraintName())) {
                throw duplicateEmail();
            }
            throw failure;
        }
    }

    @Override
    public Session login(LoginRequestDto request) {
        if (passwordBytes(request.password()) > 72) {
            throw new InvalidCredentialsException("Invalid credentials");
        }
        Teacher teacher = teachers.findByEmail(normalizeEmail(request.email())).orElse(null);
        String hash = teacher == null ? missingAccountHash : teacher.getPasswordHash();
        if (!passwords.matches(request.password(), hash) || teacher == null || teacher.isSuspended()) {
            throw new InvalidCredentialsException("Invalid credentials");
        }
        return session(refreshTokens.issue(teacher));
    }

    @Override
    public Session refresh(String token) {
        return session(refreshTokens.rotate(token));
    }

    @Override
    public void logout(String token) {
        refreshTokens.revoke(token);
    }

    @Override
    @Transactional(readOnly = true)
    public UserResponseDto profile(UUID teacherId) {
        return teachers.findById(teacherId).map(AuthServiceImpl::user)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found"));
    }

    private Session session(RefreshTokenService.Issued issued) {
        Teacher teacher = issued.teacher();
        var response = new AuthResponseDto(jwt.issue(teacher.getId(), teacher.getRole(), teacher.getAuthVersion()), "Bearer", jwt.lifetimeSeconds(), user(teacher));
        return new Session(response, issued.token(), issued.expiresAt());
    }

    private static UserResponseDto user(Teacher teacher) {
        return new UserResponseDto(teacher.getId(), teacher.getName(), teacher.getEmail(), teacher.getRole());
    }

    private static String normalizeEmail(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    private static int passwordBytes(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length;
    }

    private static DuplicateResourceException duplicateEmail() {
        return new DuplicateResourceException("This email is already registered");
    }
}
