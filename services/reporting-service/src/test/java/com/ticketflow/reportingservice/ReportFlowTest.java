package com.ticketflow.reportingservice;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class ReportFlowTest {
    @Autowired ReportListener activity;
    @Autowired MockMvc mvc;
    @MockitoBean EventCapacityClient events;

    @Test
    void countsActualSalesAndAdmissionsOnceRegardlessOfKafkaReplay() throws Exception {
        when(events.get(15L)).thenReturn(new EventCapacityClient.Capacity(40));
        publishTwice("booking.confirmed", "BookingConfirmed", 8, """
                {"eventId":15,"quantity":3}
                """);
        publishTwice("payment.succeeded", "PaymentSucceeded", 8, """
                {"paymentId":21,"amount":80.00,"status":"APPROVED"}
                """);
        publishTwice("payment.failed", "PaymentFailed", 9, """
                {"paymentId":22,"amount":120.00,"status":"DECLINED"}
                """);
        publishTwice("ticket.issued", "TicketIssued", 8, """
                {"eventId":15,"ticketCode":"ABC"}
                """);
        publishTwice("ticket.checked-in", "TicketCheckedIn", 8, """
                {"eventId":15,"ticketCode":"ABC"}
                """);
        mvc.perform(get("/api/reports/sales").param("from", "2026-12-05").param("to", "2026-12-05"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.bookings").value(1))
                .andExpect(jsonPath("$.revenue").value(80)).andExpect(jsonPath("$.ticketsIssued").value(1))
                .andExpect(jsonPath("$.checkins").value(1)).andExpect(jsonPath("$.days.length()").value(1));

        mvc.perform(get("/api/reports/occupancy").param("eventId", "15"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sold").value(3))
                .andExpect(jsonPath("$.capacity").value(40)).andExpect(jsonPath("$.checkins").value(1));
        publishTwice("booking.cancelled", "BookingCancelled", 8, """
                {"eventId":15,"quantity":3}
                """);
        mvc.perform(get("/api/reports/occupancy").param("eventId", "15"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sold").value(0));
        mvc.perform(get("/api/reports/sales").param("from", "2026-12-06").param("to", "2026-12-05"))
                .andExpect(status().isBadRequest());
    }

    private void publishTwice(String topic, String type, long booking, String payload) {
        String message = """
                {"eventId":"%s","eventType":"%s","eventVersion":1,"occurredAt":"2026-12-05T18:00:00Z",
                 "bookingId":%d,"payload":%s}
                """.formatted(UUID.randomUUID(), type, booking, payload);
        var record = new ConsumerRecord<>("ticketflow." + topic, 0, 0L, Long.toString(booking), message);
        activity.consume(record);
        activity.consume(record);
    }
}
