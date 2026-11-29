package com.example.WebChat.Rag;

import com.example.WebChat.CustomException.ChatServiceException;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.util.*;

/**
 * HTTP client for OpenAI-style Chat Completions (POST {base-url}/chat/completions), built on RestClient.
 * Works with OpenAI, Google Gemini's OpenAI-compatible endpoint, Groq, OpenRouter, Ollama, ...
 *
 * Reliability: each attempt has a short read timeout; when a model is overloaded (503), rate limited (429),
 * failing (5xx) or too slow, the next model in {@code openai.fallback-models} is tried, all within an overall deadline.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "llm.provider", havingValue = "openai", matchIfMissing = true)
public class OpenAiClient implements LlmClient {

    /** Stop starting new attempts after this long, so the user never waits minutes. */
    private static final long OVERALL_DEADLINE_MS = 75_000;
    /** Longest Retry-After we are willing to wait before retrying the same model. */
    private static final long MAX_RETRY_AFTER_MS = 5_000;

    private final RestClient restClient;
    private final String apiKey;
    private final List<String> models;
    private final int maxTokens;

    public OpenAiClient(@Value("${openai.base-url:https://api.openai.com/v1}") String baseUrl,
                        @Value("${openai.api-key:}") String apiKey,
                        @Value("${openai.model:gpt-4.1-mini}") String model,
                        @Value("${openai.fallback-models:}") String fallbackModels,
                        @Value("${openai.max-tokens:4000}") int maxTokens,
                        @Value("${openai.timeout-seconds:40}") int timeoutSeconds) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(10_000);
        factory.setReadTimeout(timeoutSeconds * 1000);
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .build();
        this.apiKey = apiKey;
        this.maxTokens = maxTokens;
        LinkedHashSet<String> all = new LinkedHashSet<>();
        all.add(model.strip());
        for (String m : fallbackModels.split(",")) {
            if (!m.isBlank()) all.add(m.strip());
        }
        this.models = List.copyOf(all);
    }

    @Override
    public String getModel() {
        return models.get(0);
    }

    /** A failure where trying again (or another model) may succeed. */
    private static final class RetryableException extends RuntimeException {
        final long retryAfterMs;
        RetryableException(String message, long retryAfterMs) {
            super(message);
            this.retryAfterMs = retryAfterMs;
        }
    }

    @Override
    public String complete(String systemPrompt, String userMessage) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new ChatServiceException("AI assistant is not configured: set the OPENAI_API_KEY environment variable on the backend");
        }

        long start = System.currentTimeMillis();
        String lastProblem = "the AI service did not respond";
        boolean rateLimited = false;

        for (String model : models) {
            for (int attempt = 1; attempt <= 2; attempt++) {
                if (System.currentTimeMillis() - start > OVERALL_DEADLINE_MS) {
                    log.warn("LLM overall deadline reached, giving up");
                    throw new ChatServiceException(finalMessage(rateLimited, lastProblem));
                }
                try {
                    return call(model, systemPrompt, userMessage);
                } catch (RetryableException e) {
                    lastProblem = e.getMessage();
                    rateLimited |= e.getMessage().contains("rate limit");
                    log.warn("LLM model {} attempt {} failed: {}", model, attempt, e.getMessage());
                    // Retry the same model once only if the server asked us to wait briefly; otherwise move on.
                    if (attempt == 1 && e.retryAfterMs > 0 && e.retryAfterMs <= MAX_RETRY_AFTER_MS) {
                        sleep(e.retryAfterMs);
                        continue;
                    }
                    break;
                }
            }
        }
        throw new ChatServiceException(finalMessage(rateLimited, lastProblem));
    }

    private static String finalMessage(boolean rateLimited, String lastProblem) {
        if (rateLimited) {
            return "AI request failed: the free-tier request limit was reached. Wait a minute and try again.";
        }
        return "AI request failed: " + lastProblem + ". Please try again in a moment.";
    }

    private String call(String model, String systemPrompt, String userMessage) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("max_completion_tokens", maxTokens);
        body.put("messages", List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userMessage)));

        long t0 = System.currentTimeMillis();
        JsonNode response;
        try {
            response = restClient.post()
                    .uri("/chat/completions")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .header("Authorization", "Bearer " + apiKey)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException e) {
            int status = e.getStatusCode().value();
            log.error("LLM API error {} from model {}: {}", status, model, abbreviate(e.getResponseBodyAsString()));
            switch (status) {
                case 429 -> throw new RetryableException("rate limit reached", retryAfterMs(e));
                case 408, 500, 502, 503, 504 -> throw new RetryableException("the model is overloaded", retryAfterMs(e));
                case 404 -> throw new RetryableException("model '" + model + "' is not available for this key", 0);
                case 401, 403 -> throw new ChatServiceException("AI request failed: the API key was rejected");
                case 400 -> throw new ChatServiceException("AI request failed: the request was invalid");
                default -> throw new ChatServiceException("AI request failed: unexpected error " + status);
            }
        } catch (RestClientException e) {
            // Connection problems and read timeouts (also while reading the body) end up here.
            log.error("LLM call to model {} failed after {} ms: {}", model, System.currentTimeMillis() - t0, e.getMessage());
            throw new RetryableException("the AI service took too long to answer", 0);
        }

        JsonNode choice = response == null ? null : response.path("choices").path(0);
        if (choice == null || choice.isMissingNode()) {
            throw new RetryableException("the AI service returned an empty answer", 0);
        }
        JsonNode message = choice.path("message");
        if (message.hasNonNull("refusal")) {
            throw new ChatServiceException("The AI assistant declined to answer this request");
        }
        String text = message.path("content").asText("").trim();
        if (text.isEmpty()) {
            throw new RetryableException("the AI service returned an empty answer", 0);
        }
        if ("length".equals(choice.path("finish_reason").asText())) {
            text += "\n\n[Answer was cut off because it reached the length limit.]";
        }
        log.info("LLM answered: model={} in {} ms, finish_reason={}, usage={}", model,
                System.currentTimeMillis() - t0, choice.path("finish_reason").asText(), response.path("usage"));
        return text;
    }

    private static long retryAfterMs(RestClientResponseException e) {
        String value = e.getResponseHeaders() == null ? null : e.getResponseHeaders().getFirst("Retry-After");
        if (value == null) return 0;
        try {
            return (long) (Double.parseDouble(value.strip()) * 1000);
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String abbreviate(String s) {
        if (s == null) return "";
        String oneLine = s.replaceAll("\\s+", " ");
        return oneLine.length() > 300 ? oneLine.substring(0, 300) + "..." : oneLine;
    }
}
