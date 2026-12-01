package com.ticketflow.ticketservice.events;

import static org.assertj.core.api.Assertions.assertThat;

import com.ticketflow.ticketservice.outbox.OutboxRepo;
import com.ticketflow.ticketservice.repos.BookingCancellationRepo;
import com.ticketflow.ticketservice.repos.TicketRepo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** What the Kafka listeners do with each kind of message (called directly, no broker needed). */
@SpringBootTest
class BookingConfirmedListenerTest {

    @Autowired
    BookingConfirmedListener listener;

    @Autowired
    BookingCancelledListener cancellations;

    @Autowired
    TicketRepo tickets;

    @Autowired
    BookingCancellationRepo cancelled;

    @Autowired
    OutboxRepo outbox;

    @BeforeEach
    void clean() {
        outbox.deleteAll();
        cancelled.deleteAll();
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

    static String cancelledMessage(long bookingId) {
        return message("99999999-9999-9999-9999-%012d".formatted(bookingId), "BookingCancelled", 1,
                bookingId, 7, 42);
    }

    @Test
    void aBookingConfirmedMessageIssuesOneTicketAndAnnouncesIt() {
        assertThat(listener.handle(confirmed(10, 7, 42)))
                .hasValueSatisfying(result -> assertThat(result.created()).isTrue());

        assertThat(tickets.findByBookingId(10L)).isPresent();
        assertThat(outbox.count()).isEqualTo(1);
    }

    @Test
    void aRedeliveredMessageDoesNotCreateASecondTicket() {
        listener.handle(confirmed(11, 7, 42));
        assertThat(listener.handle(confirmed(11, 7, 42)))
                .hasValueSatisfying(result -> assertThat(result.created()).isFalse());
        // Same booking under a new message id (booking-service published it again): still one ticket.
        listener.handle(message("22222222-2222-2222-2222-222222222222", "BookingConfirmed", 1, 11, 7, 42));

        assertThat(tickets.count()).isEqualTo(1);
        assertThat(outbox.count()).isEqualTo(1);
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
        assertThat(outbox.count()).isEqualTo(1);
    }

    @Test
    void aCancellationRevokesTheIssuedTicket() {
        listener.handle(confirmed(15, 7, 42));

        assertThat(cancellations.handle(cancelledMessage(15)))
                .hasValueSatisfying(result -> assertThat(result.revokedTicket()).isPresent());

        assertThat(tickets.findByBookingId(15L)).get().extracting(t -> t.isRevoked()).isEqualTo(true);
    }

    @Test
    void aConfirmationReadAfterTheCancellationIsSkippedAndIssuesNothing() {
        assertThat(cancellations.handle(cancelledMessage(16))).isPresent();

        assertThat(listener.handle(confirmed(16, 7, 42))).isEmpty();

        assertThat(tickets.findByBookingId(16L)).isEmpty();
        assertThat(outbox.count()).isZero();
    }

    @Test
    void cancellationMessagesThatCanNeverSucceedAreSkipped() {
        assertThat(cancellations.handle("not json")).isEmpty();
        assertThat(cancellations.handle("{\"eventType\":\"BookingCancelled\"}")).isEmpty();
        assertThat(cancellations.handle(
                message("55555555-5555-5555-5555-555555555555", "BookingCancelled", 2, 17, 7, 42))).isEmpty();
        assertThat(cancellations.handle(confirmed(17, 7, 42))).isEmpty(); // wrong type on this topic

        assertThat(cancelled.count()).isZero();
    }
}
