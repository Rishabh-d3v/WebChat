package com.example.WebChat.Rag;

/**
 * An LLM provider used by the RAG assistant. Pick one with {@code llm.provider} in application.properties
 * ("openai" or "anthropic").
 */
public interface LlmClient {

    /** Sends one system prompt + one user message and returns the model's text answer. */
    String complete(String systemPrompt, String userMessage);

    /** Model name, returned to the frontend for display. */
    String getModel();
}
