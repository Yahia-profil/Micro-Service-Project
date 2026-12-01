package com.ticketflow.aiassistantservice.llm;

import org.springframework.stereotype.Component;

@Component
public class StubLlmClient implements LlmClient {

    @Override
    public String generateAnswer(String question, String readOnlyContext) {
        if (readOnlyContext == null || readOnlyContext.isBlank()) {
            return "No catalogue or booking information available right now for your question: " + question;
        }
        return "Read-only summary based on current data: " + readOnlyContext;
    }
}