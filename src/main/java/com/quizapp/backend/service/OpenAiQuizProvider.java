package com.quizapp.backend.service;

import com.quizapp.backend.dtos.product.TypedQuestion;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** OpenAI adapter using the Responses API with store=false. */
public class OpenAiQuizProvider implements QuizAiProvider {
    public static final URI DEFAULT_BASE = URI.create("https://api.openai.com");
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final ObjectMapper json;
    private final String key;
    private final String model;
    private final URI endpoint;

    public OpenAiQuizProvider(ObjectMapper json, String key, String model, URI base) {
        this.json = json;
        this.key = key;
        this.model = model;
        this.endpoint = base.resolve("/v1/responses");
    }

    @Override
    public boolean configured() {
        return !key.isBlank() && !model.isBlank();
    }

    @Override
    public List<TypedQuestion> suggest(AiAuthoring.Request input, String sourceText) {
        Map<String, Object> payload = Map.of("model", model, "store", false, "max_output_tokens", 7000,
                "instructions", AiPrompts.AUTHORING, "input", AiPrompts.authoringInput(json, input, sourceText),
                "text", Map.of("format", Map.of("type", "json_object")));
        var questions = json.readTree(AiPrompts.unfence(output(payload))).required("questions");
        return Arrays.asList(json.treeToValue(questions, TypedQuestion[].class));
    }

    @Override
    public boolean supportsAdvice() {
        return configured();
    }

    @Override
    public String advise(AiAdvice.Context context) {
        var payload = Map.<String, Object>of("model", model, "store", false, "max_output_tokens", 500,
                "instructions", AiPrompts.advice(context), "input", json.writeValueAsString(context));
        return output(payload);
    }

    private String output(Map<String, Object> payload) {
        HttpRequest request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(40))
                .header("Authorization", "Bearer " + key).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload))).build();
        var result = json.readTree(AiHttp.send(client, request, "OpenAI", key));
        if (!"completed".equals(result.path("status").asString())) {
            throw new IllegalStateException("AI provider did not complete the request");
        }
        for (JsonNode item : result.path("output")) {
            for (JsonNode content : item.path("content")) {
                if ("output_text".equals(content.path("type").asString())) {
                    return content.path("text").asString();
                }
            }
        }
        throw new IllegalStateException("AI provider returned no output");
    }
}
