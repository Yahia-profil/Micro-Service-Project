package com.ticketflow.checkinservice.controllers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ticketflow.checkinservice.repos.CheckInRepo;
import com.ticketflow.checkinservice.signing.TicketPayload;
import com.ticketflow.checkinservice.signing.TicketSigner;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Just after a start the cancellations are not re-read yet (no consumer runs here, so they never are):
 * a valid ticket is not admitted, because it could belong to a cancelled booking.
 */
@SpringBootTest(properties = "ticketflow.revocations.require-catch-up=true")
@AutoConfigureMockMvc
@ActiveProfiles("local")
class EntranceNotReadyTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    TicketSigner signer;

    @Autowired
    CheckInRepo checkIns;

    @Test
    void aValidTicketGets503WithRetryAfterUntilTheRevocationsAreLoaded() throws Exception {
        String qr = signer.sign(new TicketPayload(42L, 7L, "TKT-7KQ2-M9XD-4HPA",
                Instant.parse("2026-11-15T12:00:00.123Z")));

        mockMvc.perform(post("/api/checkins").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"qrPayload\":\"" + qr + "\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "5"))
                .andExpect(jsonPath("$.reason").value("REVOCATIONS_NOT_READY"));

        assertThat(checkIns.count()).isZero();
    }
}
