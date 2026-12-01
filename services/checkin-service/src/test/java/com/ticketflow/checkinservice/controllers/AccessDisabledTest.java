package com.ticketflow.checkinservice.controllers;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Without the "local" profile no HTTP route admits a ticket or lists entries: nothing checks the gate
 * agent's role yet, so the routes stay off until that check exists.
 */
@SpringBootTest
@AutoConfigureMockMvc
class AccessDisabledTest {

    @Autowired
    MockMvc mockMvc;

    @Test
    void theScanAndListRoutesDoNotExistOutsideTheLocalProfile() throws Exception {
        mockMvc.perform(post("/api/checkins").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"qrPayload\":\"TF1.x.y\"}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/checkins").param("eventId", "7")).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/checkins/{code}", "TKT-0000-0000-0000")).andExpect(status().isNotFound());
    }

    @Test
    void theSimulatedCancellationDoesNotExistOutsideTheLocalProfile() throws Exception {
        mockMvc.perform(post("/dev/booking-cancelled").contentType(MediaType.APPLICATION_JSON)
                        .content(CheckInApiTest.cancelled(1)))
                .andExpect(status().isNotFound());
    }
}
