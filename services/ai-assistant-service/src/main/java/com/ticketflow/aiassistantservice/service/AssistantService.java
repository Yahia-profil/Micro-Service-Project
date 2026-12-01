package com.ticketflow.aiassistantservice.service;

import com.ticketflow.aiassistantservice.client.ReadOnlyCatalogueBookingClient;
import com.ticketflow.aiassistantservice.dto.AskRequest;
import com.ticketflow.aiassistantservice.dto.AskResponse;
import com.ticketflow.aiassistantservice.dto.EventPageResponse;
import com.ticketflow.aiassistantservice.dto.EventSummary;
import com.ticketflow.aiassistantservice.llm.LlmClient;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class AssistantService {

    private static final Logger log = LoggerFactory.getLogger(AssistantService.class);

    private final boolean enabled;
    private final ReadOnlyCatalogueBookingClient readOnlyClient;
    private final LlmClient llmClient;

    public AssistantService(
            @Value("${assistant.enabled:false}") boolean enabled,
            ReadOnlyCatalogueBookingClient readOnlyClient,
            LlmClient llmClient
    ) {
        this.enabled = enabled;
        this.readOnlyClient = readOnlyClient;
        this.llmClient = llmClient;
    }

    public AskResponse ask(AskRequest request) {
        if (!enabled) {
            return new AskResponse("Assistant is disabled (assistant.enabled=false).");
        }

        String question = request.question().trim();
        if (isWriteOrMutationRequest(question)) {
            return new AskResponse(
                    "I cannot confirm, pay for, cancel a booking, or modify a profile. "
                            + "I can only provide public catalogue information."
            );
        }

        try {
            String context = buildPublicCatalogueContext();
            String answer = llmClient.generateAnswer(question, context);
            if (answer == null || answer.isBlank()) {
                return new AskResponse("Assistant is temporarily unavailable.");
            }
            return new AskResponse(answer);
        } catch (Exception ex) {
            log.warn("Assistant error while answering public catalogue question: {}", ex.getMessage());
            return new AskResponse("Assistant is temporarily unavailable.");
        }
    }

    private boolean isWriteOrMutationRequest(String question) {
        String lower = question.toLowerCase(Locale.ROOT);
        return lower.contains("annul")
                || lower.contains("cancel")
                || lower.contains("confirm")
                || lower.contains("confirme")
                || lower.contains("pay")
                || lower.contains("paie")
                || lower.contains("paiement")
                || lower.contains("modif")
                || lower.contains("update profile")
                || lower.contains("profil");
    }

    /**
     * Limité strictement au catalogue public tant que l'identité du demandeur
     * et la propriété d'une réservation ne sont pas vérifiées côté serveur.
     */
    private String buildPublicCatalogueContext() {
        EventPageResponse page = readOnlyClient.fetchEventsPage(0, 20);
        List<EventSummary> events = page.content();
        if (events.isEmpty()) {
            return "No public events available or event-service unavailable.";
        }
        return events.stream()
                .map(e -> "Event #" + e.id() + " (" + e.title() + ", city=" + e.city()
                        + ", availableCapacity=" + e.availableCapacity() + ")")
                .collect(Collectors.joining("; "));
    }
}
