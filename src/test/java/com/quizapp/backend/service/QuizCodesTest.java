package com.quizapp.backend.service;

import com.quizapp.backend.exception.ResourceNotFoundException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class QuizCodesTest {
    @Test
    void generatesEightCharactersAndNormalizesPublicInput() {
        assertThat(new QuizCodes().generate()).matches("[A-Z0-9]{8}");
        assertThat(QuizCodes.normalize("  abcd1234 ")).isEqualTo("ABCD1234");
        assertThatThrownBy(() -> QuizCodes.normalize("bad-code")).isInstanceOf(ResourceNotFoundException.class);
    }
}
