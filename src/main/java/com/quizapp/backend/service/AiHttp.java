package com.quizapp.backend.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;
import java.util.regex.Pattern;

/** Sends AI provider requests with a bounded response size; failures never carry the API key. */
final class AiHttp {
    static final long RESPONSE_LIMIT = 1_048_576;
    private static final Logger log = LoggerFactory.getLogger(AiHttp.class);
    private static final Pattern ERROR_STATUS = Pattern.compile("\"status\"\\s*:\\s*\"([A-Z_]+)\"");

    private AiHttp() {}

    static String send(HttpClient client, HttpRequest request, String provider, String secret) {
        try {
            var response = client.send(request, ignored -> bounded());
            String body = new String(response.body(), StandardCharsets.UTF_8);
            if (response.statusCode() / 100 != 2) {
                var status = ERROR_STATUS.matcher(body);
                String reason = status.find() ? status.group(1) : "unknown";
                log.warn("{} AI request failed with HTTP {} ({})", provider, response.statusCode(), scrub(reason, secret));
                throw new IllegalStateException("AI provider declined the request (HTTP " + response.statusCode() + ")");
            }
            return body;
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("AI provider request was interrupted");
        } catch (IOException error) {
            log.warn("{} AI request failed: {}", provider, error.getClass().getSimpleName());
            throw new IllegalStateException("AI provider request failed");
        }
    }

    private static String scrub(String text, String secret) {
        return secret == null || secret.isBlank() ? text : text.replace(secret, "<key>");
    }

    private static HttpResponse.BodySubscriber<byte[]> bounded() {
        return new HttpResponse.BodySubscriber<>() {
            private final HttpResponse.BodySubscriber<byte[]> bytes = HttpResponse.BodySubscribers.ofByteArray();
            private Flow.Subscription upstream;
            private long remaining = RESPONSE_LIMIT;

            @Override public CompletionStage<byte[]> getBody() { return bytes.getBody(); }

            @Override public void onSubscribe(Flow.Subscription subscription) {
                upstream = subscription;
                bytes.onSubscribe(subscription);
            }

            @Override public void onNext(List<ByteBuffer> buffers) {
                remaining -= buffers.stream().mapToLong(ByteBuffer::remaining).sum();
                if (remaining < 0) {
                    upstream.cancel();
                    bytes.onError(new IOException("AI response exceeded its size limit"));
                } else {
                    bytes.onNext(buffers);
                }
            }

            @Override public void onError(Throwable failure) { bytes.onError(failure); }
            @Override public void onComplete() { bytes.onComplete(); }
        };
    }
}
