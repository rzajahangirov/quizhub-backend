package com.quizapp.backend.service;

import com.quizapp.backend.exception.ResourceNotFoundException;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.Locale;
import java.util.regex.Pattern;

@Component
public class QuizCodes {
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final Pattern VALID = Pattern.compile("[A-Z0-9]{8}");
    private final SecureRandom random = new SecureRandom();

    public String generate() {
        var code = new StringBuilder(8);
        for (int index = 0; index < 8; index++) {
            code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return code.toString();
    }

    public static String normalize(String code) {
        String normalized = code.strip().toUpperCase(Locale.ROOT);
        if (!VALID.matcher(normalized).matches()) {
            throw new ResourceNotFoundException("Quiz not found");
        }
        return normalized;
    }
}
