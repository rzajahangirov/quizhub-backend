package com.quizapp.backend.payloads;

import org.slf4j.MDC;

import java.util.Map;
import java.util.UUID;

public record ApiError(String code, String message, Map<String, String> fieldErrors, String traceId) {
    public static ApiError of(String code, String message) {
        return of(code, message, Map.of());
    }

    public static ApiError of(String code, String message, Map<String, String> errors) {
        String traceId = MDC.get("traceId");
        return new ApiError(code, message, errors, traceId == null ? UUID.randomUUID().toString() : traceId);
    }
}
