package com.quizapp.backend.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OpaqueTokensTest {
    @Test
    void generatesOpaqueTokensAndHashesThemToLowercaseSha256() {
        var tokens = new OpaqueTokens();
        String raw = tokens.generate();
        assertThat(tokens.hasValidFormat(raw)).isTrue();
        assertThat(tokens.hasValidFormat("other-purpose-token")).isFalse();
        assertThat(tokens.hash(raw)).matches("[0-9a-f]{64}").isNotEqualTo(raw);
        assertThat(tokens.hash(raw)).isEqualTo(tokens.hash(raw));
    }
}
