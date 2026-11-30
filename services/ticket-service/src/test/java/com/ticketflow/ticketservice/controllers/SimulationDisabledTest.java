package com.ticketflow.ticketservice.controllers;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** Without the "local" profile nobody can issue a ticket over HTTP. */
@SpringBootTest
@AutoConfigureMockMvc
class SimulationDisabledTest {

    @Autowired
    MockMvc mockMvc;

    @Test
    void theSimulatedDeliveryDoesNotExistOutsideTheLocalProfile() throws Exception {
        mockMvc.perform(post("/dev/booking-confirmed").contentType(MediaType.APPLICATION_JSON)
                        .content(TicketApiTest.message(1, 7, 42)))
                .andExpect(status().isNotFound());
    }
}
