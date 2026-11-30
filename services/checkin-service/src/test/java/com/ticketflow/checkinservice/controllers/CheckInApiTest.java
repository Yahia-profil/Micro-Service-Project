package com.ticketflow.checkinservice.controllers;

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

import com.ticketflow.checkinservice.events.CheckInEventPublisher;
import com.ticketflow.checkinservice.events.TicketCheckedInEvent;
import com.ticketflow.checkinservice.repos.CheckInRepo;
import com.ticketflow.checkinservice.signing.TicketPayload;
import com.ticketflow.checkinservice.signing.TicketSigner;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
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

    @MockitoBean
    CheckInEventPublisher publisher;

    @BeforeEach
    void clean() {
        checkIns.deleteAll();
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

        ArgumentCaptor<TicketCheckedInEvent> published = ArgumentCaptor.forClass(TicketCheckedInEvent.class);
        verify(publisher, times(1)).ticketCheckedIn(published.capture());
        TicketCheckedInEvent event = published.getValue();
        assertThat(event.eventType()).isEqualTo("TicketCheckedIn");
        assertThat(event.eventVersion()).isEqualTo(1);
        assertThat(event.eventId()).isNotNull();
        assertThat(event.bookingId()).isEqualTo(42L);
        assertThat(event.payload().eventId()).isEqualTo(7L);
        assertThat(event.payload().ticketCode()).isEqualTo("TKT-7KQ2-M9XD-4HPA");
        assertThat(event.payload().gate()).isEqualTo("A1");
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
        String firstAt = com.jayway.jsonpath.JsonPath.read(first, "$.checkedInAt");

        scan(qr, 7L, "B2")
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.reason").value("ALREADY_CHECKED_IN"))
                .andExpect(jsonPath("$.checkedInAt").value(firstAt))
                .andExpect(jsonPath("$.gate").value("A1"));

        assertThat(checkIns.count()).isEqualTo(1);
        verify(publisher, times(1)).ticketCheckedIn(any());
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
        verify(publisher, never()).ticketCheckedIn(any());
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
}
