package com.ticketflow.ticketservice.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.ticketflow.ticketservice.repos.TicketRepo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** What the Kafka listener does with each kind of message (called directly, no broker needed). */
@SpringBootTest
class BookingConfirmedListenerTest {

    @Autowired
    BookingConfirmedListener listener;

    @Autowired
    TicketRepo tickets;

    @MockitoBean
    TicketEventPublisher publisher;

    @BeforeEach
    void clean() {
        tickets.deleteAll();
    }

    static String message(String messageId, String type, int version, long bookingId, long eventId,
                          long customerId) {
        return """
                {"eventId":"%s","eventType":"%s","eventVersion":%d,"occurredAt":"2026-11-15T12:00:00Z",
                 "bookingId":%d,"payload":{"eventId":%d,"customerId":%d}}
                """.formatted(messageId, type, version, bookingId, eventId, customerId);
    }

    static String confirmed(long bookingId, long eventId, long customerId) {
        return message("11111111-1111-1111-1111-%012d".formatted(bookingId), "BookingConfirmed", 1,
                bookingId, eventId, customerId);
    }

    @Test
    void aBookingConfirmedMessageIssuesOneTicketAndAnnouncesIt() {
        assertThat(listener.handle(confirmed(10, 7, 42)))
                .hasValueSatisfying(result -> assertThat(result.created()).isTrue());

        assertThat(tickets.findByBookingId(10L)).isPresent();
        verify(publisher, times(1)).ticketIssued(any());
    }

    @Test
    void aRedeliveredMessageDoesNotCreateASecondTicket() {
        listener.handle(confirmed(11, 7, 42));
        assertThat(listener.handle(confirmed(11, 7, 42)))
                .hasValueSatisfying(result -> assertThat(result.created()).isFalse());
        // Same booking under a new message id (booking-service published it again): still one ticket.
        listener.handle(message("22222222-2222-2222-2222-222222222222", "BookingConfirmed", 1, 11, 7, 42));

        assertThat(tickets.count()).isEqualTo(1);
        verify(publisher, times(1)).ticketIssued(any());
    }

    @Test
    void messagesThatCanNeverSucceedAreSkippedWithoutThrowing() {
        listener.handle(confirmed(12, 7, 42));

        assertThat(listener.handle("not json")).isEmpty();
        assertThat(listener.handle("{\"eventType\":\"BookingConfirmed\"}")).isEmpty();
        assertThat(listener.handle(
                message("33333333-3333-3333-3333-333333333333", "BookingCancelled", 1, 13, 7, 42))).isEmpty();
        assertThat(listener.handle(
                message("44444444-4444-4444-4444-444444444444", "BookingConfirmed", 2, 14, 7, 42))).isEmpty();
        assertThat(listener.handle(confirmed(12, 8, 42))).isEmpty(); // same booking, other event: conflict

        assertThat(tickets.count()).isEqualTo(1);
        assertThat(tickets.findByBookingId(12L)).get().extracting(t -> t.getEventId()).isEqualTo(7L);
        verify(publisher, times(1)).ticketIssued(any());
    }
}
