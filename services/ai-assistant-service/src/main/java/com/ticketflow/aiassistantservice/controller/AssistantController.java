package com.ticketflow.aiassistantservice.controller;

import com.ticketflow.aiassistantservice.dto.AskRequest;
import com.ticketflow.aiassistantservice.dto.AskResponse;
import com.ticketflow.aiassistantservice.dto.TelegramUpdate;
import com.ticketflow.aiassistantservice.service.AssistantService;
import jakarta.validation.Valid;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AssistantController {

    private static final Pattern BOOKING_REFERENCE =
            Pattern.compile("(?iu)(?:réservation|reservation|booking)\\s*#?\\s*([0-9]{1,18})\\b");
    private static final Pattern STATUS_REQUEST = Pattern.compile("(?iu)\\b(?:statut|status)\\b");
    private final AssistantService assistantService;
    private final Optional<BookingStatusController> bookingStatus;

    public AssistantController(AssistantService assistantService, Optional<BookingStatusController> bookingStatus) {
        this.assistantService = assistantService;
        this.bookingStatus = bookingStatus;
    }

    @PostMapping("/api/assistant/ask")
    public ResponseEntity<AskResponse> ask(@Valid @RequestBody AskRequest request,
                                           @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false)
                                           String authorization) {
        var reference = BOOKING_REFERENCE.matcher(request.question());
        if (bookingStatus.isPresent() && STATUS_REQUEST.matcher(request.question()).find() && reference.find()) {
            long bookingId = Long.parseLong(reference.group(1));
            var result = bookingStatus.get().status(bookingId, authorization);
            return ResponseEntity.ok(new AskResponse("Réservation #" + result.bookingId() + " — " + result.status()));
        }
        return ResponseEntity.ok(assistantService.ask(request));
    }

    /**
     * Le webhook Telegram passe par le même assistant limité au catalogue public
     * tant que l'identité du demandeur et la propriété de la réservation ne sont pas vérifiées.
     */
    @PostMapping("/api/telegram/webhook")
    public ResponseEntity<AskResponse> telegramWebhook(@RequestBody TelegramUpdate update) {
        if (update == null || update.message() == null || update.message().text() == null
                || update.message().text().isBlank()) {
            return ResponseEntity.ok(new AskResponse("Empty Telegram message ignored."));
        }
        AskResponse response = assistantService.ask(new AskRequest(update.message().text()));
        return ResponseEntity.ok(response);
    }
}
