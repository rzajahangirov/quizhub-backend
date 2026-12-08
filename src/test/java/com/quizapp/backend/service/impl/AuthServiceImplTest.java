package com.quizapp.backend.service.impl;

import com.quizapp.backend.dtos.auth.request.RegisterRequestDto;
import com.quizapp.backend.exception.BusinessRuleException;
import com.quizapp.backend.repository.TeacherRepository;
import com.quizapp.backend.security.JwtService;
import com.quizapp.backend.service.RefreshTokenService;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class AuthServiceImplTest {
    @Test
    void checksPasswordLengthInUtf8BytesBeforeDatabaseAccess() {
        var teachers = mock(TeacherRepository.class);
        var service = new AuthServiceImpl(teachers, mock(PasswordEncoder.class),
                mock(JwtService.class), mock(RefreshTokenService.class));
        assertThatThrownBy(() -> service.register(new RegisterRequestDto("Teacher", "t@example.test", "short")))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> service.register(new RegisterRequestDto("Teacher", "t@example.test", "é".repeat(37))))
                .isInstanceOf(BusinessRuleException.class);
        verifyNoInteractions(teachers);
    }
}
