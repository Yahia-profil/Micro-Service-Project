package com.ticketflow.aiassistantservice.service;

import com.ticketflow.aiassistantservice.client.ReadOnlyCatalogueBookingClient;
import com.ticketflow.aiassistantservice.dto.AskRequest;
import com.ticketflow.aiassistantservice.dto.AskResponse;
import com.ticketflow.aiassistantservice.dto.BookingSummary;
import com.ticketflow.aiassistantservice.dto.EventSummary;
import com.ticketflow.aiassistantservice.llm.LlmClient;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class AssistantService {

    private static final Logger log = LoggerFactory.getLogger(AssistantService.class);
    private static final Pattern NUMBER_PATTERN = Pattern.compile("\\b(\\d+)\\b");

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
                            + "I can only provide read-only information about events and booking status."
            );
        }

        try {
            String context = buildReadOnlyContext(question);
            String answer = llmClient.generateAnswer(question, context);
            if (answer == null || answer.isBlank()) {
                return new AskResponse("Assistant is temporarily unavailable.");
            }
            return new AskResponse(answer);
        } catch (Exception ex) {
            log.warn("Assistant error while answering read-only question: {}", ex.getMessage());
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

    private String buildReadOnlyContext(String question) {
        String lower = question.toLowerCase(Locale.ROOT);
        if (lower.contains("booking") || lower.contains("réservation") || lower.contains("reservation")) {
            Long bookingId = extractFirstNumber(question);
            if (bookingId != null) {
                Optional<BookingSummary> booking = readOnlyClient.findBookingById(bookingId);
                return booking
                        .map(b -> "Booking #" + b.id() + ": status=" + b.status()
                                + ", eventId=" + b.eventId() + ", quantity=" + b.quantity())
                        .orElse("Booking #" + bookingId + " not found or booking-service unavailable.");
            }
        }

        List<EventSummary> events = readOnlyClient.searchEvents();
        if (events.isEmpty()) {
            return "No events available or event-service unavailable.";
        }
        return events.stream()
                .map(e -> "Event #" + e.id() + " (" + e.title() + ", city=" + e.city()
                        + ", availableSeats=" + e.availableSeats() + ")")
                .collect(Collectors.joining("; "));
    }

    private Long extractFirstNumber(String text) {
        Matcher matcher = NUMBER_PATTERN.matcher(text);
        if (matcher.find()) {
            try {
                return Long.parseLong(matcher.group(1));
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }
}