package com.ticketflow.aiassistantservice;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ticketflow.aiassistantservice.client.ReadOnlyCatalogueBookingClient;
import com.ticketflow.aiassistantservice.dto.BookingSummary;
import com.ticketflow.aiassistantservice.dto.EventSummary;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "assistant.enabled=true")
class EnabledAssistantControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ReadOnlyCatalogueBookingClient readOnlyClient;

    @Test
    void shouldAnswerCatalogueQuestionInReadOnlyMode() throws Exception {
        when(readOnlyClient.searchEvents()).thenReturn(
                List.of(new EventSummary(1L, "Jazz Night", "Casablanca", 45))
        );

        mockMvc.perform(post("/api/assistant/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "question": "Quels concerts ce mois-ci ?"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer", containsString("Jazz Night")));
    }

    @Test
    void shouldAnswerBookingStatusQuestionInReadOnlyMode() throws Exception {
        when(readOnlyClient.findBookingById(12L)).thenReturn(
                Optional.of(new BookingSummary(12L, "CONFIRMED", 1L, 2))
        );

        mockMvc.perform(post("/api/assistant/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "question": "Quel est le statut de ma réservation 12 ?"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer", containsString("CONFIRMED")));
    }

    @Test
    void shouldRefuseForbiddenWriteActions() throws Exception {
        mockMvc.perform(post("/api/assistant/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "question": "Annule ma réservation 12"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer", containsString("cannot")));

        verifyNoInteractions(readOnlyClient);
    }

    @Test
    void shouldHandleTelegramWebhookMessage() throws Exception {
        when(readOnlyClient.searchEvents()).thenReturn(
                List.of(new EventSummary(2L, "Tech Summit", "Rabat", 100))
        );

        mockMvc.perform(post("/api/telegram/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "message": {
                                    "chatId": 999,
                                    "text": "Quels événements sont disponibles ?"
                                  }
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer", containsString("Tech Summit")));
    }
}