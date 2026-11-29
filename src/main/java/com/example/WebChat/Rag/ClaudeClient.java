package com.example.WebChat.Rag;

import com.example.WebChat.CustomException.ChatServiceException;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Thin HTTP client for the Anthropic Messages API (POST /v1/messages), built on Spring's RestClient.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "llm.provider", havingValue = "anthropic")
public class ClaudeClient implements LlmClient {

    private static final String API_VERSION = "2026-10-21";
    private static final String FALLBACK_BETA = "server-side-fallback-2026-07-01";

    private final RestClient restClient;
    private final String apiKey;
    private final String model;
    private final String effort;
    private final int maxTokens;

    public ClaudeClient(@Value("${anthropic.base-url:https://api.anthropic.com}") String baseUrl,
                        @Value("${anthropic.api-key:}") String apiKey,
                        @Value("${anthropic.model:claude-opus-5-5}") String model,
                        @Value("${anthropic.effort:medium}") String effort,
                        @Value("${anthropic.max-tokens:16000}") int maxTokens) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(10_000);
        factory.setReadTimeout(180_000);
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .defaultHeader("anthropic-version", API_VERSION)
                .build();
        this.apiKey = apiKey;
        this.model = model;
        this.effort = effort;
        this.maxTokens = maxTokens;
    }

    @Override
    public String getModel() {
        return model;
    }

    /** Sends one system prompt + one user message and returns the model's text answer. */
    @Override
    public String complete(String systemPrompt, String userMessage) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new ChatServiceException("AI assistant is not configured: set the ANTHROPIC_API_KEY environment variable on the backend");
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("max_tokens", maxTokens);
        body.put("system", systemPrompt);
        body.put("messages", List.of(Map.of("role", "user", "content", userMessage)));
        body.put("output_config", Map.of("effort", effort));
        // If the primary model declines on a safety classifier, let the API re-run the request on a fallback model.
        body.put("fallbacks", "default");

        JsonNode response;
        try {
            response = restClient.post()
                    .uri("/v1/messages")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("x-api-key", apiKey)
                    .header("anthropic-beta", FALLBACK_BETA)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException e) {
            log.error("Claude API error {}: {}", e.getStatusCode(), e.getResponseBodyAsString());
            int status = e.getStatusCode().value();
            String reason = switch (status) {
                case 401, 403 -> "the API key was rejected";
                case 429 -> "rate limit reached, try again shortly";
                case 400 -> "the request was invalid";
                default -> status >= 500 ? "the AI service is temporarily unavailable" : "unexpected error " + status;
            };
            throw new ChatServiceException("AI request failed: " + reason);
        } catch (ResourceAccessException e) {
            log.error("Could not reach Claude API", e);
            throw new ChatServiceException("AI request failed: could not reach the AI service");
        }

        if (response == null) {
            throw new ChatServiceException("AI request failed: empty response");
        }

        String stopReason = response.path("stop_reason").asText("");
        if ("refusal".equals(stopReason)) {
            throw new ChatServiceException("The AI assistant declined to answer this request");
        }

        // Content can contain thinking / fallback blocks too; only collect text blocks.
        StringBuilder text = new StringBuilder();
        for (JsonNode block : response.path("content")) {
            if ("text".equals(block.path("type").asText())) {
                text.append(block.path("text").asText());
            }
        }
        if ("max_tokens".equals(stopReason)) {
            text.append("\n\n[Answer was cut off because it reached the length limit.]");
        }
        log.info("Claude answered with model={} stop_reason={} usage={}",
                response.path("model").asText(), stopReason, response.path("usage"));
        return text.toString().trim();
    }
}
