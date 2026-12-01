package com.ticketflow.aiassistantservice.controller;

import com.ticketflow.aiassistantservice.dto.AskRequest;
import com.ticketflow.aiassistantservice.dto.AskResponse;
import com.ticketflow.aiassistantservice.dto.TelegramUpdate;
import com.ticketflow.aiassistantservice.service.AssistantService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AssistantController {

    private final AssistantService assistantService;

    public AssistantController(AssistantService assistantService) {
        this.assistantService = assistantService;
    }

    @PostMapping("/api/assistant/ask")
    public ResponseEntity<AskResponse> ask(@Valid @RequestBody AskRequest request) {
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