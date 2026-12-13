package com.quizapp.backend.config;

import com.quizapp.backend.dtos.product.TypedQuestion;
import com.quizapp.backend.service.AiAuthoring;
import com.quizapp.backend.service.GeminiQuizProvider;
import com.quizapp.backend.service.OpenAiQuizProvider;
import com.quizapp.backend.service.QuizAiProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.util.List;
import java.util.Locale;

/**
 * Chooses the optional AI adapter from AI_PROVIDER (openai or gemini) with AI_API_KEY and AI_MODEL.
 * A blank or unknown provider leaves AI disabled, so the API keeps answering 503 AI_NOT_CONFIGURED.
 * AI_BASE_URL overrides the provider origin, for example for a local stub.
 */
@Configuration
public class AiProviderConfig {
    private static final Logger log = LoggerFactory.getLogger(AiProviderConfig.class);

    static final QuizAiProvider DISABLED = new QuizAiProvider() {
        @Override public boolean configured() { return false; }
        @Override public List<TypedQuestion> suggest(AiAuthoring.Request request, String sourceText) { throw new AiAuthoring.Unavailable(); }
    };

    @Bean
    QuizAiProvider quizAiProvider(ObjectMapper json, @Value("${AI_PROVIDER:}") String provider, @Value("${AI_API_KEY:}") String key,
                                  @Value("${AI_MODEL:}") String model, @Value("${AI_BASE_URL:}") String baseUrl) {
        var selected = select(json, provider, key, model, baseUrl);
        if (selected.configured()) log.info("AI provider {} enabled with model {}", provider.strip().toLowerCase(Locale.ROOT), model.strip());
        return selected;
    }

    public static QuizAiProvider select(ObjectMapper json, String provider, String key, String model, String baseUrl) {
        String name = provider == null ? "" : provider.strip().toLowerCase(Locale.ROOT);
        String apiKey = key == null ? "" : key.strip();
        String modelName = model == null ? "" : model.strip();
        return switch (name) {
            case "", "none", "disabled" -> DISABLED;
            case "openai" -> new OpenAiQuizProvider(json, apiKey, modelName, base(baseUrl, OpenAiQuizProvider.DEFAULT_BASE));
            case "gemini", "google" -> new GeminiQuizProvider(json, apiKey, modelName, base(baseUrl, GeminiQuizProvider.DEFAULT_BASE));
            default -> {
                log.warn("Unsupported AI_PROVIDER '{}'; AI features stay disabled", name);
                yield DISABLED;
            }
        };
    }

    private static URI base(String override, URI fallback) {
        return override == null || override.isBlank() ? fallback : URI.create(override.strip());
    }
}
