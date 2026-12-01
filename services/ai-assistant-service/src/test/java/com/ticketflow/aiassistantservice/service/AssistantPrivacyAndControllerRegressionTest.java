package com.ticketflow.aiassistantservice.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketflow.aiassistantservice.client.ReadOnlyCatalogueBookingClient;
import com.ticketflow.aiassistantservice.controller.AssistantController;
import com.ticketflow.aiassistantservice.dto.AskRequest;
import com.ticketflow.aiassistantservice.dto.AskResponse;
import com.ticketflow.aiassistantservice.dto.EventPageResponse;
import com.ticketflow.aiassistantservice.dto.EventSummary;
import com.ticketflow.aiassistantservice.dto.TelegramUpdate;
import com.ticketflow.aiassistantservice.llm.LlmClient;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;

@ExtendWith(MockitoExtension.class)
class AssistantPrivacyAndControllerRegressionTest {

    @Mock
    private ReadOnlyCatalogueBookingClient readOnlyClient;

    @Mock
    private LlmClient llmClient;

    @Test
    void askAndTelegramWebhookShouldRestrictContextToPublicCatalogueOnly() throws Exception {
        EventPageResponse page = new EventPageResponse(
                List.of(new EventSummary(1L, "Concert Marina", "Casablanca", 30)),
                0,
                20,
                1L,
                1,
                true
        );
        when(readOnlyClient.fetchEventsPage(0, 20)).thenReturn(page);
        when(llmClient.generateAnswer(any(), any())).thenReturn("Voici les événements publics disponibles.");

        AssistantService service = new AssistantService(true, readOnlyClient, llmClient);
        AssistantController controller = new AssistantController(service, java.util.Optional.empty());

        TelegramUpdate telegramUpdate = new ObjectMapper().readValue(
                "{\"message\":{\"text\":\"Voir réservation #77 svp\"}}",
                TelegramUpdate.class
        );

        ResponseEntity<AskResponse> askResponse = controller.ask(
                new AskRequest("Quel est le statut de ma réservation #77 ?"), null
        );
        ResponseEntity<AskResponse> webhookResponse = controller.telegramWebhook(telegramUpdate);

        assertEquals(200, askResponse.getStatusCode().value());
        assertEquals(200, webhookResponse.getStatusCode().value());

        ArgumentCaptor<String> contextCaptor = ArgumentCaptor.forClass(String.class);
        verify(llmClient, times(2)).generateAnswer(any(), contextCaptor.capture());

        for (String ctx : contextCaptor.getAllValues()) {
            assertTrue(ctx.contains("Concert Marina"));
            assertFalse(ctx.contains("Booking #77"));
        }
        verify(readOnlyClient, never()).findBookingById(any());
        verify(readOnlyClient, atLeastOnce()).fetchEventsPage(eq(0), anyInt());
    }
}
