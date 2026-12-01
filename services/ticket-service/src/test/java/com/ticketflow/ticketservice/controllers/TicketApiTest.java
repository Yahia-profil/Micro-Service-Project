package com.ticketflow.ticketservice.controllers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ticketflow.ticketservice.outbox.OutboxEvent;
import com.ticketflow.ticketservice.outbox.OutboxRepo;
import com.ticketflow.ticketservice.repos.BookingCancellationRepo;
import com.ticketflow.ticketservice.repos.TicketRepo;
import com.ticketflow.ticketservice.signing.TicketPayload;
import com.ticketflow.ticketservice.signing.TicketSigner;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * "local" demo profile: issuing and cancelling through the simulated deliveries, then reading through
 * the (demo-only) API. The TicketIssued message is checked in the outbox, where it is written with the
 * ticket.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
class TicketApiTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    TicketRepo tickets;

    @Autowired
    BookingCancellationRepo cancellations;

    @Autowired
    OutboxRepo outbox;

    @Autowired
    TicketSigner signer;

    @BeforeEach
    void clean() {
        outbox.deleteAll();
        cancellations.deleteAll();
        tickets.deleteAll();
    }

    static String message(long bookingId, long eventId, long customerId) {
        return """
                {"eventId":"00000000-0000-0000-0000-%012d","eventType":"BookingConfirmed","eventVersion":1,
                 "occurredAt":"2026-11-15T12:00:00Z","bookingId":%d,
                 "payload":{"eventId":%d,"customerId":%d}}
                """.formatted(bookingId, bookingId, eventId, customerId);
    }

    static String cancelled(long bookingId) {
        return """
                {"eventId":"cccccccc-0000-0000-0000-%012d","eventType":"BookingCancelled","eventVersion":1,
                 "occurredAt":"2026-11-16T09:00:00Z","bookingId":%d,"payload":{"reason":"customer request"}}
                """.formatted(bookingId, bookingId);
    }

    private ResultActions deliver(String json) throws Exception {
        return mockMvc.perform(post("/dev/booking-confirmed").contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions cancel(String json) throws Exception {
        return mockMvc.perform(post("/dev/booking-cancelled").contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private List<OutboxEvent> issuedMessages(long bookingId) {
        return outbox.findAll().stream().filter(e -> e.getMessageKey().equals(Long.toString(bookingId))).toList();
    }

    @Test
    void aConfirmedBookingGetsASignedTicketAndItsAnnouncementIsStoredWithIt() throws Exception {
        String body = deliver(message(1, 7, 42))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.bookingId").value(1))
                .andExpect(jsonPath("$.eventId").value(7))
                .andExpect(jsonPath("$.customerId").value(42))
                .andExpect(jsonPath("$.status").value("VALID"))
                .andExpect(jsonPath("$.code").isString())
                .andReturn().getResponse().getContentAsString();
        String code = JsonPath.read(body, "$.code");
        String qr = JsonPath.read(body, "$.qrPayload");

        TicketPayload signed = signer.verify(qr);
        assertThat(signed.bookingId()).isEqualTo(1L);
        assertThat(signed.eventId()).isEqualTo(7L);
        assertThat(signed.ticketCode()).isEqualTo(code);

        List<OutboxEvent> issued = issuedMessages(1);
        assertThat(issued).hasSize(1);
        OutboxEvent message = issued.getFirst();
        assertThat(message.getTopic()).isEqualTo("ticketflow.ticket.issued");
        assertThat(message.getEventType()).isEqualTo("TicketIssued");
        assertThat(message.getPublishedAt()).isNull(); // the relay sends it
        assertThat((String) JsonPath.read(message.getPayload(), "$.eventId"))
                .isEqualTo(message.getEventId().toString());
        assertThat((Integer) JsonPath.read(message.getPayload(), "$.eventVersion")).isEqualTo(1);
        assertThat((String) JsonPath.read(message.getPayload(), "$.payload.ticketCode")).isEqualTo(code);
        assertThat(message.getPayload()).doesNotContain("qrPayload");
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
        assertThat(issuedMessages(3)).hasSize(1); // the replay writes no second message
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
        cancel(cancelled(5).replace("\"bookingId\":5,", "")).andExpect(status().isBadRequest());

        assertThat(tickets.count()).isZero();
        assertThat(cancellations.count()).isZero();
        assertThat(outbox.count()).isZero();
    }

    @Test
    void aCancelledBookingRevokesItsTicketAndNoLongerExposesTheQr() throws Exception {
        String code = JsonPath.read(deliver(message(6, 7, 42)).andReturn().getResponse().getContentAsString(),
                "$.code");

        cancel(cancelled(6))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.firstNotice").value(true))
                .andExpect(jsonPath("$.revokedTicketCode").value(code));
        cancel(cancelled(6)).andExpect(jsonPath("$.firstNotice").value(false)); // replay: harmless

        mockMvc.perform(get("/api/tickets/{bookingId}", 6))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REVOKED"))
                .andExpect(jsonPath("$.revokedAt").isString())
                .andExpect(jsonPath("$.qrPayload").doesNotExist());
        // A late redelivery of the confirmation does not bring a valid ticket back.
        deliver(message(6, 7, 42)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REVOKED"));
    }

    @Test
    void aCancellationReceivedBeforeTheConfirmationPreventsTheTicket() throws Exception {
        cancel(cancelled(8))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revokedTicketCode").doesNotExist());

        deliver(message(8, 7, 42))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Booking 8 was cancelled: no ticket is issued"));

        assertThat(tickets.findByBookingId(8L)).isEmpty();
        assertThat(issuedMessages(8)).isEmpty();
    }
}
