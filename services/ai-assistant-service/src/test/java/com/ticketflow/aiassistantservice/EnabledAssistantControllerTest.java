package com.ticketflow.aiassistantservice;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ticketflow.aiassistantservice.client.ReadOnlyCatalogueBookingClient;
import com.ticketflow.aiassistantservice.dto.EventPageResponse;
import com.ticketflow.aiassistantservice.dto.EventSummary;
import java.util.List;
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
        when(readOnlyClient.fetchEventsPage(0, 20)).thenReturn(
                new EventPageResponse(
                        List.of(new EventSummary(1L, "Jazz Night", "Casablanca", 45)),
                        0,
                        20,
                        1L,
                        1,
                        true
                )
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
    void shouldNotExposePrivateBookingDetailsAndStayRestrictedToPublicCatalogue() throws Exception {
        when(readOnlyClient.fetchEventsPage(0, 20)).thenReturn(
                new EventPageResponse(
                        List.of(new EventSummary(1L, "Jazz Night", "Casablanca", 45)),
                        0,
                        20,
                        1L,
                        1,
                        true
                )
        );

        mockMvc.perform(post("/api/assistant/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "question": "Quel est le statut de ma réservation 12 ?"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer", not(containsString("CONFIRMED"))));

        verify(readOnlyClient, never()).findBookingById(any());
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
    void shouldHandleTelegramWebhookMessageInPublicCatalogueMode() throws Exception {
        when(readOnlyClient.fetchEventsPage(0, 20)).thenReturn(
                new EventPageResponse(
                        List.of(new EventSummary(2L, "Tech Summit", "Rabat", 100)),
                        0,
                        20,
                        1L,
                        1,
                        true
                )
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

        verify(readOnlyClient, never()).findBookingById(any());
    }
}