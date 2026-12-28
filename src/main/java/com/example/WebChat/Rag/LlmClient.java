package com.example.WebChat.Rag;


public interface LlmClient {

    String complete(String systemPrompt, String userMessage);

    String getModel();
}
