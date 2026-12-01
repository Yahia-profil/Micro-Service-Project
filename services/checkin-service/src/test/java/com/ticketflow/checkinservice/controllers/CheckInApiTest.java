package com.ticketflow.checkinservice.controllers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ticketflow.checkinservice.outbox.OutboxEvent;
import com.ticketflow.checkinservice.outbox.OutboxRepo;
import com.ticketflow.checkinservice.repos.CheckInRepo;
import com.ticketflow.checkinservice.repos.RevokedBookingRepo;
import com.ticketflow.checkinservice.signing.TicketPayload;
import com.ticketflow.checkinservice.signing.TicketSigner;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** "local" demo profile: the scan routes exist only there until the gate agent's role is checked. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
class CheckInApiTest {

    /** The golden ticket of the TF1 contract: booking 42, event 7, TKT-7KQ2-M9XD-4HPA. */
    private static final String GOLDEN_QR = "TF1.NDJ8N3xUS1QtN0tRMi1NOVhELTRIUEF8MjAyNi0xMS0xNVQxMjowMDowMC4xMjNa"
            + ".wiotKlufeu13ZpyrX65YRUzrZw86DLBNY86Wwpm30Z8";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    CheckInRepo checkIns;

    @Autowired
    TicketSigner signer;

    @Autowired
    RevokedBookingRepo revoked;

    @Autowired
    OutboxRepo outbox;

    @BeforeEach
    void clean() {
        checkIns.deleteAll();
        revoked.deleteAll();
        outbox.deleteAll();
    }

    static String cancelled(long bookingId) {
        return """
                {"eventId":"cccccccc-0000-0000-0000-%012d","eventType":"BookingCancelled","eventVersion":1,
                 "occurredAt":"2026-11-16T09:00:00Z","bookingId":%d,"payload":{"reason":"customer request"}}
                """.formatted(bookingId, bookingId);
    }

    private ResultActions cancel(long bookingId) throws Exception {
        return mockMvc.perform(post("/dev/booking-cancelled").contentType(MediaType.APPLICATION_JSON)
                .content(cancelled(bookingId)));
    }

    private String ticket(long bookingId, long eventId, String code) {
        return signer.sign(new TicketPayload(bookingId, eventId, code, Instant.parse("2026-11-15T12:00:00.123Z")));
    }

    private ResultActions scan(String qr, Long eventId, String gate) throws Exception {
        String eventField = eventId == null ? "" : ",\"eventId\":" + eventId;
        String gateField = gate == null ? "" : ",\"gate\":\"" + gate + "\"";
        return mockMvc.perform(post("/api/checkins").contentType(MediaType.APPLICATION_JSON)
                .content("{\"qrPayload\":\"" + qr + "\"" + eventField + gateField + "}"));
    }

    /** The body of the team guide: only the QR. */
    private ResultActions scan(String qr) throws Exception {
        return scan(qr, null, null);
    }

    @Test
    void aTicketIssuedByTicketServiceIsAdmittedAndAnnounced() throws Exception {
        scan(GOLDEN_QR, 7L, "A1")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ticketCode").value("TKT-7KQ2-M9XD-4HPA"))
                .andExpect(jsonPath("$.bookingId").value(42))
                .andExpect(jsonPath("$.eventId").value(7))
                .andExpect(jsonPath("$.gate").value("A1"))
                .andExpect(jsonPath("$.checkedInAt").isString());

        // The announcement is committed with the entry, in the outbox; OutboxRelay sends it.
        assertThat(outbox.findAll()).hasSize(1);
        OutboxEvent message = outbox.findAll().getFirst();
        assertThat(message.getTopic()).isEqualTo("ticketflow.ticket.checked-in");
        assertThat(message.getMessageKey()).isEqualTo("42");
        assertThat(message.getEventType()).isEqualTo("TicketCheckedIn");
        assertThat(message.getPublishedAt()).isNull();
        String json = message.getPayload();
        assertThat((String) JsonPath.read(json, "$.eventId")).isEqualTo(message.getEventId().toString());
        assertThat((Integer) JsonPath.read(json, "$.eventVersion")).isEqualTo(1);
        assertThat((Integer) JsonPath.read(json, "$.bookingId")).isEqualTo(42);
        assertThat((Integer) JsonPath.read(json, "$.payload.eventId")).isEqualTo(7);
        assertThat((String) JsonPath.read(json, "$.payload.ticketCode")).isEqualTo("TKT-7KQ2-M9XD-4HPA");
        assertThat((String) JsonPath.read(json, "$.payload.gate")).isEqualTo("A1");
    }

    @Test
    void theQrAloneIsEnoughAndASecondScanIs409() throws Exception {
        scan(GOLDEN_QR)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ticketCode").value("TKT-7KQ2-M9XD-4HPA"))
                .andExpect(jsonPath("$.eventId").value(7));
        scan(GOLDEN_QR)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.reason").value("ALREADY_CHECKED_IN"));

        assertThat(checkIns.count()).isEqualTo(1);
    }

    @Test
    void aSecondScanIsRefusedWithTheFirstEntry() throws Exception {
        String qr = ticket(1, 7, "TKT-AAAA-BBBB-CCCC");
        String first = scan(qr, 7L, "A1").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String firstAt = JsonPath.read(first, "$.checkedInAt");

        scan(qr, 7L, "B2")
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.reason").value("ALREADY_CHECKED_IN"))
                .andExpect(jsonPath("$.checkedInAt").value(firstAt))
                .andExpect(jsonPath("$.gate").value("A1"));

        assertThat(checkIns.count()).isEqualTo(1);
        assertThat(outbox.count()).isEqualTo(1);
    }

    @Test
    void aForgedTicketIsRejected() throws Exception {
        String[] parts = GOLDEN_QR.split("\\.");
        String otherBody = ticket(43, 7, "TKT-7KQ2-M9XD-4HPA").split("\\.")[1];

        scan(parts[0] + "." + otherBody + "." + parts[2])
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.reason").value("INVALID_TICKET"))
                .andExpect(jsonPath("$.detail").value("This QR code is not a valid ticket"));
        scan("not-a-ticket")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("INVALID_TICKET"));

        assertThat(checkIns.count()).isZero();
        assertThat(outbox.count()).isZero();
    }

    @Test
    void aGenuineTicketForAnotherEventIsRejectedAndStaysUsable() throws Exception {
        scan(GOLDEN_QR, 8L, null)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.reason").value("WRONG_EVENT"));
        assertThat(checkIns.count()).isZero();

        scan(GOLDEN_QR, 7L, null).andExpect(status().isCreated()); // still valid at the right door
    }

    @Test
    void anInvalidRequestIs400() throws Exception {
        mockMvc.perform(post("/api/checkins").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"eventId\":7}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/checkins").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"qrPayload\":\"\"}"))
                .andExpect(status().isBadRequest());
        scan(GOLDEN_QR, -1L, null).andExpect(status().isBadRequest());

        assertThat(checkIns.count()).isZero();
    }

    @Test
    void theEntryCanBeLookedUpByTicketCode() throws Exception {
        scan(GOLDEN_QR, 7L, "A1").andExpect(status().isCreated());

        mockMvc.perform(get("/api/checkins/{code}", "TKT-7KQ2-M9XD-4HPA"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingId").value(42))
                .andExpect(jsonPath("$.gate").value("A1"));
        mockMvc.perform(get("/api/checkins/{code}", "TKT-0000-0000-0000"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void theEntriesOfAnEventAreListedOldestFirst() throws Exception {
        scan(ticket(1, 7, "TKT-AAAA-AAAA-AAA1"), null, "A1").andExpect(status().isCreated());
        scan(ticket(2, 7, "TKT-AAAA-AAAA-AAA2"), null, "B2").andExpect(status().isCreated());
        scan(ticket(3, 8, "TKT-AAAA-AAAA-AAA3"), null, "A1").andExpect(status().isCreated());

        mockMvc.perform(get("/api/checkins").param("eventId", "7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].ticketCode").value("TKT-AAAA-AAAA-AAA1"))
                .andExpect(jsonPath("$[1].ticketCode").value("TKT-AAAA-AAAA-AAA2"));
        mockMvc.perform(get("/api/checkins").param("eventId", "99"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(get("/api/checkins").param("eventId", "0"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aValidQrIsRefusedOnceItsBookingIsCancelled() throws Exception {
        assertThat(signer.verify(GOLDEN_QR).bookingId()).isEqualTo(42L); // genuine, correctly signed

        cancel(42).andExpect(status().isOk()).andExpect(jsonPath("$.firstNotice").value(true));

        scan(GOLDEN_QR, 7L, "A1")
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.reason").value("TICKET_REVOKED"))
                .andExpect(jsonPath("$.detail")
                        .value("Ticket TKT-7KQ2-M9XD-4HPA was revoked: its booking was cancelled"));
        assertThat(checkIns.count()).isZero();
        assertThat(outbox.count()).isZero();

        cancel(42).andExpect(jsonPath("$.firstNotice").value(false)); // replay: harmless
        scan(GOLDEN_QR).andExpect(jsonPath("$.reason").value("TICKET_REVOKED"));
    }

    @Test
    void aCancellationLearntBeforeTheTicketWasIssuedAlsoRevokesIt() throws Exception {
        cancel(77).andExpect(status().isOk());

        // The ticket is signed afterwards (cancellation read first: the two topics are not ordered).
        String issuedLater = ticket(77, 7, "TKT-LATE-LATE-LATE");

        scan(issuedLater, 7L, "A1")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.reason").value("TICKET_REVOKED"));
        assertThat(checkIns.count()).isZero();
    }

    @Test
    void aCancellationOnlyRevokesItsOwnBooking() throws Exception {
        cancel(41).andExpect(status().isOk());

        scan(GOLDEN_QR, 7L, "A1").andExpect(status().isCreated()); // booking 42 is still valid
    }
}
