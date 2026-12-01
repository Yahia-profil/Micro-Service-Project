package com.ticketflow.ticketservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.ticketflow.ticketservice.entities.Ticket;
import com.ticketflow.ticketservice.events.BookingCancelledListener;
import com.ticketflow.ticketservice.events.BookingConfirmedListener;
import com.ticketflow.ticketservice.outbox.EventSender;
import com.ticketflow.ticketservice.outbox.OutboxEvent;
import com.ticketflow.ticketservice.outbox.OutboxRelay;
import com.ticketflow.ticketservice.outbox.OutboxRepo;
import com.ticketflow.ticketservice.service.TicketQueryService;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.apache.kafka.common.errors.TimeoutException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Restart on the same H2 file database: the service is started, used, stopped, then started again.
 * Tickets, revocations, cancellations received before issuance and outbox messages not yet acknowledged
 * by Kafka must all survive. The Kafka sender is replaced: down during the first run, up during the second.
 */
class RestartTest {

    @TempDir
    Path dataDir;

    private static String confirmed(long bookingId) {
        return """
                {"eventId":"11111111-1111-1111-1111-%012d","eventType":"BookingConfirmed","eventVersion":1,
                 "occurredAt":"2026-12-01T10:00:00Z","bookingId":%d,"payload":{"eventId":7,"customerId":42}}
                """.formatted(bookingId, bookingId);
    }

    private static String cancelled(long bookingId) {
        return """
                {"eventId":"cccccccc-0000-0000-0000-%012d","eventType":"BookingCancelled","eventVersion":1,
                 "occurredAt":"2026-12-01T11:00:00Z","bookingId":%d,"payload":{"reason":"customer request"}}
                """.formatted(bookingId, bookingId);
    }

    private ConfigurableApplicationContext start(EventSender sender) {
        // Command-line arguments: they take precedence over the test application.properties (in-memory H2).
        return new SpringApplicationBuilder(TicketServiceApplication.class)
                .initializers(ctx -> ctx.getBeanFactory().registerSingleton("testEventSender", sender))
                .run("--spring.datasource.url=jdbc:h2:file:" + dataDir.resolve("ticket-service").toAbsolutePath(),
                        "--spring.jpa.hibernate.ddl-auto=update",
                        "--ticketflow.events.publisher=test",
                        "--server.port=0");
    }

    @Test
    void ticketsRevocationsAndPendingMessagesSurviveARestart() {
        Ticket issued;
        List<UUID> pendingEventIds;
        EventSender brokerDown = event -> {
            throw new TimeoutException("Topic ticketflow.ticket.issued not present in metadata after 5000 ms");
        };
        try (ConfigurableApplicationContext app = start(brokerDown)) {
            BookingConfirmedListener confirmations = app.getBean(BookingConfirmedListener.class);
            BookingCancelledListener cancellations = app.getBean(BookingCancelledListener.class);
            issued = confirmations.handle(confirmed(901)).orElseThrow().ticket();
            confirmations.handle(confirmed(902));
            cancellations.handle(cancelled(902)); // revoked after issuance
            cancellations.handle(cancelled(903)); // cancelled before its confirmation arrives

            assertThat(app.getBean(OutboxRelay.class).publishPending()).isZero(); // Kafka down
            pendingEventIds = app.getBean(OutboxRepo.class).findAll().stream()
                    .filter(e -> e.getPublishedAt() == null).map(OutboxEvent::getEventId).toList();
            assertThat(pendingEventIds).hasSize(2);
        }

        List<OutboxEvent> sent = new ArrayList<>();
        try (ConfigurableApplicationContext app = start(sent::add)) {
            TicketQueryService tickets = app.getBean(TicketQueryService.class);

            // The ticket is still there, unchanged (same code and QR), and the revoked one stays revoked.
            Ticket again = tickets.byBookingId(901L);
            assertThat(again.getCode()).isEqualTo(issued.getCode());
            assertThat(again.getQrPayload()).isEqualTo(issued.getQrPayload());
            assertThat(again.isRevoked()).isFalse();
            assertThat(tickets.byBookingId(902L).isRevoked()).isTrue();

            // A redelivered confirmation does not issue a second ticket; the early cancellation still blocks 903.
            BookingConfirmedListener confirmations = app.getBean(BookingConfirmedListener.class);
            assertThat(confirmations.handle(confirmed(901)).orElseThrow().created()).isFalse();
            assertThat(confirmations.handle(confirmed(903))).isEmpty();

            // Kafka is back: the messages kept across the restart are published, with the same eventIds.
            assertThat(app.getBean(OutboxRelay.class).publishPending()).isEqualTo(2);
            assertThat(sent).extracting(OutboxEvent::getEventId).containsExactlyElementsOf(pendingEventIds);
        }
    }
}
