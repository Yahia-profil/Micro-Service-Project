package com.ticketflow.ticketservice.controllers;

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
 * Without the "local" profile no HTTP route issues, cancels or reveals a ticket: the reading routes
 * return a usable QR without checking ownership, so they stay off until that check exists.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SimulationDisabledTest {

    @Autowired
    MockMvc mockMvc;

    @Test
    void theSimulatedDeliveriesDoNotExistOutsideTheLocalProfile() throws Exception {
        mockMvc.perform(post("/dev/booking-confirmed").contentType(MediaType.APPLICATION_JSON)
                        .content(TicketApiTest.message(1, 7, 42)))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/dev/booking-cancelled").contentType(MediaType.APPLICATION_JSON)
                        .content(TicketApiTest.cancelled(1)))
                .andExpect(status().isNotFound());
    }

    @Test
    void theTicketReadingRoutesDoNotExistOutsideTheLocalProfile() throws Exception {
        mockMvc.perform(get("/api/tickets/{bookingId}", 1)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/tickets/code/{code}", "TKT-0000-0000-0000")).andExpect(status().isNotFound());
    }
}
