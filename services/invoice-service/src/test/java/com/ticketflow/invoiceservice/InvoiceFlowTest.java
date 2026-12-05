package com.ticketflow.invoiceservice;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class InvoiceFlowTest {
    @Autowired InvoiceListener payments;
    @Autowired MockMvc mvc;

    @Test
    void approvedPaymentProducesOnlyOneInvoiceEvenAfterReplay() throws Exception {
        String message = """
                {"eventId":"8ceb3f0e-a35e-4af7-ba11-085285ca146d","eventType":"PaymentSucceeded",
                 "eventVersion":1,"occurredAt":"2026-12-05T18:00:00Z","bookingId":81,
                 "payload":{"paymentId":99,"customerId":4,"amount":125.00,"status":"APPROVED"}}
                """;
        payments.receive(message.replace("APPROVED", "DECLINED"));
        mvc.perform(get("/api/invoices/99")).andExpect(status().isNotFound());
        payments.receive(message);
        payments.receive(message);
        payments.receive(message.replace("125.00", "200.00"));
        mvc.perform(get("/api/invoices").param("bookingId", "81").param("customerId", "4"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].number").value("INV-2026-000099"))
                .andExpect(jsonPath("$[0].amount").value(125));
        mvc.perform(get("/api/invoices").param("customerId", "5"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/invoices")).andExpect(status().isBadRequest());
    }
}
