package com.ticketflow.ticketservice.controllers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ticketflow.ticketservice.events.TicketEventPublisher;
import com.ticketflow.ticketservice.events.TicketIssuedEvent;
import com.ticketflow.ticketservice.repos.TicketRepo;
import com.ticketflow.ticketservice.signing.TicketPayload;
import com.ticketflow.ticketservice.signing.TicketSigner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Issuing through the simulated ticketflow.booking.confirmed delivery, then reading through the API. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
class TicketApiTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    TicketRepo tickets;

    @Autowired
    TicketSigner signer;

    @MockitoBean
    TicketEventPublisher publisher;

    @BeforeEach
    void clean() {
        tickets.deleteAll();
    }

    static String message(long bookingId, long eventId, long customerId) {
        return """
                {"eventId":"00000000-0000-0000-0000-%012d","eventType":"BookingConfirmed","eventVersion":1,
                 "occurredAt":"2026-11-15T12:00:00Z","bookingId":%d,
                 "payload":{"eventId":%d,"customerId":%d}}
                """.formatted(bookingId, bookingId, eventId, customerId);
    }

    private ResultActions deliver(String json) throws Exception {
        return mockMvc.perform(post("/dev/booking-confirmed").contentType(MediaType.APPLICATION_JSON).content(json));
    }

    @Test
    void aConfirmedBookingGetsASignedTicketAndItIsAnnounced() throws Exception {
        String body = deliver(message(1, 7, 42))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.bookingId").value(1))
                .andExpect(jsonPath("$.eventId").value(7))
                .andExpect(jsonPath("$.customerId").value(42))
                .andExpect(jsonPath("$.code").isString())
                .andReturn().getResponse().getContentAsString();
        String code = JsonPath.read(body, "$.code");
        String qr = JsonPath.read(body, "$.qrPayload");

        TicketPayload signed = signer.verify(qr);
        assertThat(signed.bookingId()).isEqualTo(1L);
        assertThat(signed.eventId()).isEqualTo(7L);
        assertThat(signed.ticketCode()).isEqualTo(code);

        ArgumentCaptor<TicketIssuedEvent> published = ArgumentCaptor.forClass(TicketIssuedEvent.class);
        verify(publisher, times(1)).ticketIssued(published.capture());
        TicketIssuedEvent issued = published.getValue();
        assertThat(issued.eventType()).isEqualTo("TicketIssued");
        assertThat(issued.eventVersion()).isEqualTo(1);
        assertThat(issued.eventId()).isNotNull();
        assertThat(issued.bookingId()).isEqualTo(1L);
        assertThat(issued.payload().eventId()).isEqualTo(7L);
        assertThat(issued.payload().ticketCode()).isEqualTo(code);
    }

    @Test
    void theTicketIsReadByBookingAndByCode() throws Exception {
        String body = deliver(message(2, 7, 42)).andReturn().getResponse().getContentAsString();
        String code = JsonPath.read(body, "$.code");
        String qr = JsonPath.read(body, "$.qrPayload");

        mockMvc.perform(get("/api/tickets/{bookingId}", 2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.qrPayload").value(qr));
        mockMvc.perform(get("/api/tickets/code/{code}", code))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingId").value(2));
    }

    @Test
    void aReplayedMessageReturnsTheSameTicketWithoutANewOne() throws Exception {
        String first = deliver(message(3, 7, 42)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        deliver(message(3, 7, 42))
                .andExpect(status().isOk())
                .andExpect(content().json(first));

        assertThat(tickets.count()).isEqualTo(1);
        verify(publisher, times(1)).ticketIssued(any()); // the replay publishes nothing
    }

    @Test
    void sameBookingWithAnotherEventOrCustomerIsAConflict() throws Exception {
        deliver(message(4, 7, 42)).andExpect(status().isCreated());

        deliver(message(4, 8, 42))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        deliver(message(4, 7, 43)).andExpect(status().isConflict());

        assertThat(tickets.findByBookingId(4L)).get().extracting(t -> t.getEventId()).isEqualTo(7L);
    }

    @Test
    void unknownTicketsAre404Problems() throws Exception {
        mockMvc.perform(get("/api/tickets/{bookingId}", 999))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("No ticket for booking 999"));
        mockMvc.perform(get("/api/tickets/code/{code}", "TKT-0000-0000-0000"))
                .andExpect(status().isNotFound());
    }

    @Test
    void anInvalidMessageIsRejectedAndIssuesNothing() throws Exception {
        deliver(message(5, 7, 42).replace("\"bookingId\":5,", "")).andExpect(status().isBadRequest());
        deliver(message(5, 7, 42).replace("\"bookingId\":5", "\"bookingId\":-1")).andExpect(status().isBadRequest());
        deliver(message(5, 7, 42).replace("\"customerId\":42", "\"customerId\":null")).andExpect(status().isBadRequest());

        assertThat(tickets.count()).isZero();
        verify(publisher, never()).ticketIssued(any());
    }
}
