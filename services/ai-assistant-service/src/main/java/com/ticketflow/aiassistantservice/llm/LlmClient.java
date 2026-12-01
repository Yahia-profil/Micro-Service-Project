package com.ticketflow.aiassistantservice.llm;

public interface LlmClient {
    String generateAnswer(String question, String readOnlyContext);
}