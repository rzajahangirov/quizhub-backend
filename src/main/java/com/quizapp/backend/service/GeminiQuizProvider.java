package com.quizapp.backend.service;

import com.quizapp.backend.dtos.product.TypedQuestion;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Google Gemini adapter using the generateContent REST API; the key travels only in the x-goog-api-key header. */
public class GeminiQuizProvider implements QuizAiProvider {
    public static final URI DEFAULT_BASE = URI.create("https://generativelanguage.googleapis.com");
    // Thinking models spend part of these budgets on reasoning; measured: 7 drafted questions took about 45 s.
    private static final int AUTHORING_TOKENS = 32_768;
    private static final int ADVICE_TOKENS = 8_192;
    private static final Duration AUTHORING_TIMEOUT = Duration.ofSeconds(180);
    // Advice is synchronous and must finish before the Vercel relay's 55-second deadline.
    private static final Duration ADVICE_TIMEOUT = Duration.ofSeconds(45);
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final ObjectMapper json;
    private final String key;
    private final String model;
    private final URI base;

    public GeminiQuizProvider(ObjectMapper json, String key, String model, URI base) {
        this.json = json;
        this.key = key;
        this.model = model.startsWith("models/") ? model.substring("models/".length()) : model;
        this.base = base;
    }

    @Override
    public boolean configured() {
        return !key.isBlank() && !model.isBlank();
    }

    @Override
    public boolean supportsAdvice() {
        return configured();
    }

    @Override
    public List<TypedQuestion> suggest(AiAuthoring.Request input, String sourceText) {
        String text = generate(AiPrompts.AUTHORING, AiPrompts.authoringInput(json, input, sourceText), true, AUTHORING_TOKENS, AUTHORING_TIMEOUT);
        var questions = json.readTree(AiPrompts.unfence(text)).required("questions");
        return Arrays.asList(json.treeToValue(questions, TypedQuestion[].class));
    }

    @Override
    public String advise(AiAdvice.Context context) {
        return generate(AiPrompts.advice(context), json.writeValueAsString(context), false, ADVICE_TOKENS, ADVICE_TIMEOUT);
    }

    @Override
    public String adviseInBackground(AiAdvice.Context context) {
        return generate(AiPrompts.advice(context), json.writeValueAsString(context), false, ADVICE_TOKENS, AUTHORING_TIMEOUT);
    }

    private String generate(String instructions, String input, boolean jsonOutput, int maxTokens, Duration timeout) {
        var generation = new LinkedHashMap<String, Object>();
        generation.put("maxOutputTokens", maxTokens);
        generation.put("temperature", 0.4);
        if (jsonOutput) {
            generation.put("responseMimeType", "application/json");
        } else if (model.startsWith("gemini-3.8-flash")) {
            generation.put("thinkingConfig", Map.of("thinkingLevel", "LOW"));
        }
        Map<String, Object> payload = Map.of(
                "systemInstruction", Map.of("parts", List.of(Map.of("text", instructions))),
                "contents", List.of(Map.of("role", "user", "parts", List.of(Map.of("text", input)))),
                "generationConfig", generation);
        URI endpoint = base.resolve("/v1beta/models/" + URLEncoder.encode(model, StandardCharsets.UTF_8) + ":generateContent");
        HttpRequest request = HttpRequest.newBuilder(endpoint).timeout(timeout)
                .header("x-goog-api-key", key).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload))).build();
        JsonNode result = json.readTree(AiHttp.send(client, request, "Gemini", key));
        if (result.path("promptFeedback").has("blockReason")) {
            throw new IllegalStateException("AI provider blocked the request");
        }
        JsonNode candidate = result.path("candidates").path(0);
        String finish = candidate.path("finishReason").asString("");
        var text = new StringBuilder();
        for (JsonNode part : candidate.path("content").path("parts")) {
            if (!part.path("thought").asBoolean(false) && part.has("text")) text.append(part.path("text").asString());
        }
        if (!"STOP".equals(finish) || text.isEmpty()) {
            throw new IllegalStateException("AI provider returned no usable output (" + (finish.isEmpty() ? "no candidate" : finish) + ")");
        }
        return text.toString();
    }
}
