package com.ticketflow.notificationservice;

import com.ticketflow.notificationservice.entity.Notification;
import com.ticketflow.notificationservice.repository.NotificationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;

import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ticketflow.notificationservice.service.NotificationSender;
import com.ticketflow.notificationservice.service.NotificationService;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.ticketflow.notificationservice.event.NotificationEventListener;
import org.apache.kafka.clients.consumer.ConsumerRecord;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@SpringBootTest(properties = {
        "spring.config.import=optional:configserver:http://localhost:8888",
        "spring.cloud.config.enabled=false",
        "eureka.client.enabled=false",
        "server.port=0"
})
@AutoConfigureMockMvc
class NotificationServiceApplicationTests {

    @Autowired
    private NotificationRepository repository;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private NotificationService notificationService;

    @MockitoSpyBean
    private NotificationSender notificationSender;

    @Autowired
    private NotificationEventListener notificationEventListener;

    @Test
    void contextLoads() {
    }

    @Test
    @Transactional
    void rejectsDuplicateEventId() {
        UUID eventId = UUID.randomUUID();

        repository.saveAndFlush(new Notification(
                eventId, 99L, "log", "Booking confirmed", "Your booking is confirmed.", Instant.now()
        ));

        assertThrows(DataIntegrityViolationException.class, () ->
                repository.saveAndFlush(new Notification(
                        eventId, 99L, "log", "Booking confirmed", "Duplicate message.", Instant.now()
                ))
        );
    }

    @Test
    @Transactional
    void listsOnlyTheRecipientsNotificationsNewestFirst() throws Exception {
        Instant earlier = Instant.parse("2026-12-01T10:00:00Z");
        Instant later = earlier.plusSeconds(60);

        saveNotification(99L, "Earlier message", earlier);
        saveNotification(99L, "Latest message", later);
        saveNotification(100L, "Another recipient's message", later);

        mockMvc.perform(get("/api/notifications").param("recipient", "99"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].subject").value("Latest message"))
                .andExpect(jsonPath("$[1].subject").value("Earlier message"));
    }

    @Test
    @Transactional
    void returnsTheRequestedNotification() throws Exception {
        Notification saved = saveNotification(99L, "Booking confirmed", Instant.now());

        mockMvc.perform(get("/api/notifications/{id}", saved.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recipient").value(99))
                .andExpect(jsonPath("$.subject").value("Booking confirmed"));
    }

    @Test
    void returnsProblemDetailForAnUnknownNotification() throws Exception {
        mockMvc.perform(get("/api/notifications/{id}", Long.MAX_VALUE))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Notification not found"));
    }

    private Notification saveNotification(Long recipient, String subject, Instant sentAt) {
        return repository.saveAndFlush(new Notification(
                UUID.randomUUID(), recipient, "log", subject, "Test message", sentAt
        ));
    }

    @Test
    void savesAndSendsOnlyOnceWhenAnEventIsReplayed() {
        UUID eventId = UUID.randomUUID();
        Long recipient = 101L;

        notificationService.notify(eventId, recipient, "Booking confirmed", "Your booking is confirmed.");
        notificationService.notify(eventId, recipient, "Booking confirmed", "Your booking is confirmed.");

        var notifications = repository.findByRecipientOrderBySentAtDescIdDesc(recipient);
        assertEquals(1, notifications.size());
        assertEquals(eventId, notifications.getFirst().getEventId());

        verify(notificationSender, times(1)).send(argThat(
                notification -> eventId.equals(notification.getEventId())
        ));
    }

    @Test
    @Transactional
    void turnsBookingConfirmedIntoANotification() {
        UUID eventId = UUID.randomUUID();
        String message = """
            {
              "eventId": "%s",
              "eventType": "BookingConfirmed",
              "eventVersion": 1,
              "bookingId": 10,
              "payload": {"bookingId": 10, "customerId": 102, "eventId": 7}
            }
            """.formatted(eventId);

        notificationEventListener.receive(
                new ConsumerRecord<>("ticketflow.booking.confirmed", 0, 0L, "10", message)
        );

        var notifications = repository.findByRecipientOrderBySentAtDescIdDesc(102L);
        assertEquals(1, notifications.size());
        assertEquals(eventId, notifications.getFirst().getEventId());
        assertEquals("Booking confirmed", notifications.getFirst().getSubject());
    }

    @Test
    @Transactional
    void turnsDeclinedPaymentIntoANotification() {
        UUID eventId = UUID.randomUUID();
        String message = """
            {
              "eventId": "%s",
              "eventType": "PaymentFailed",
              "eventVersion": 1,
              "bookingId": 11,
              "payload": {"paymentId": 42, "customerId": 103, "status": "DECLINED"}
            }
            """.formatted(eventId);

        notificationEventListener.receive(
                new ConsumerRecord<>("ticketflow.payment.failed", 0, 0L, "11", message)
        );

        var notifications = repository.findByRecipientOrderBySentAtDescIdDesc(103L);
        assertEquals(1, notifications.size());
        assertEquals(eventId, notifications.getFirst().getEventId());
        assertEquals("Payment declined", notifications.getFirst().getSubject());
    }

    @ParameterizedTest
    @CsvSource({
            "ticketflow.booking.expired, BookingExpired, Booking expired",
            "ticketflow.waitlist.offer, WaitlistOffer, Waitlist offer"
    })
    @Transactional
    void createsANotificationForExpirationAndWaitlistOffers(
            String topic, String eventType, String expectedSubject
    ) {
        UUID eventId = UUID.randomUUID();
        String message = """
            {
              "eventId": "%s",
              "eventType": "%s",
              "eventVersion": 1,
              "occurredAt": "2026-12-05T18:00:00Z",
              "payload": {"customerId": 104, "eventId": 7}
            }
            """.formatted(eventId, eventType);

        notificationEventListener.receive(
                new ConsumerRecord<>(topic, 0, 0L, "7", message)
        );

        var notifications = repository.findByRecipientOrderBySentAtDescIdDesc(104L);
        assertEquals(1, notifications.size());
        assertEquals(eventId, notifications.getFirst().getEventId());
        assertEquals(expectedSubject, notifications.getFirst().getSubject());
    }
}