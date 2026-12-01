package com.ticketflow.checkinservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ticketflow.checkinservice.dto.CheckInRequest;
import com.ticketflow.checkinservice.events.BookingCancelledListener;
import com.ticketflow.checkinservice.exceptions.AlreadyCheckedInException;
import com.ticketflow.checkinservice.exceptions.TicketRejectedException;
import com.ticketflow.checkinservice.exceptions.TicketRejectedException.Reason;
import com.ticketflow.checkinservice.outbox.EventSender;
import com.ticketflow.checkinservice.outbox.OutboxEvent;
import com.ticketflow.checkinservice.outbox.OutboxRelay;
import com.ticketflow.checkinservice.outbox.OutboxRepo;
import com.ticketflow.checkinservice.service.CheckInService;
import com.ticketflow.checkinservice.signing.TicketPayload;
import com.ticketflow.checkinservice.signing.TicketSigner;
import java.nio.file.Path;
import java.time.Instant;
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
 * Entries, revocations and outbox messages not yet acknowledged by Kafka must all survive.
 * The Kafka sender is replaced: down during the first run, up during the second.
 */
class RestartTest {

    private static final String CANCELLED_2 = """
            {"eventId":"cccccccc-0000-0000-0000-000000000802","eventType":"BookingCancelled","eventVersion":1,
             "occurredAt":"2026-12-01T11:00:00Z","bookingId":802,"payload":{"reason":"customer request"}}
            """;

    @TempDir
    Path dataDir;

    private ConfigurableApplicationContext start(EventSender sender) {
        // Command-line arguments: they take precedence over the test application.properties (in-memory H2).
        return new SpringApplicationBuilder(CheckinServiceApplication.class)
                .initializers(ctx -> ctx.getBeanFactory().registerSingleton("testEventSender", sender))
                .run("--spring.datasource.url=jdbc:h2:file:" + dataDir.resolve("checkin-service").toAbsolutePath(),
                        "--spring.jpa.hibernate.ddl-auto=update",
                        "--ticketflow.events.publisher=test",
                        "--server.port=0");
    }

    private static String qr(ConfigurableApplicationContext app, long bookingId, String code) {
        return app.getBean(TicketSigner.class).sign(new TicketPayload(bookingId, 7L, code,
                Instant.parse("2026-11-15T12:00:00Z")));
    }

    @Test
    void entriesRevocationsAndPendingMessagesSurviveARestart() {
        UUID pendingEventId;
        Instant firstScan;
        EventSender brokerDown = event -> {
            throw new TimeoutException("Topic ticketflow.ticket.checked-in not present in metadata after 5000 ms");
        };
        try (ConfigurableApplicationContext app = start(brokerDown)) {
            CheckInService service = app.getBean(CheckInService.class);
            app.getBean(BookingCancelledListener.class).handle(CANCELLED_2);

            firstScan = service.admit(new CheckInRequest(qr(app, 801, "TKT-REST-ART0-0001"), 7L, "A1"))
                    .getCheckedInAt();
            assertThat(app.getBean(OutboxRelay.class).publishPending()).isZero(); // Kafka down

            OutboxEvent pending = app.getBean(OutboxRepo.class).findAll().getFirst();
            assertThat(pending.getPublishedAt()).isNull();
            pendingEventId = pending.getEventId();
        }

        List<OutboxEvent> sent = new ArrayList<>();
        try (ConfigurableApplicationContext app = start(sent::add)) {
            CheckInService service = app.getBean(CheckInService.class);

            // The ticket scanned before the restart is still refused, with the first scan's details.
            assertThatThrownBy(() -> service.admit(new CheckInRequest(qr(app, 801, "TKT-REST-ART0-0001"), 7L, "B2")))
                    .isInstanceOfSatisfying(AlreadyCheckedInException.class, e -> {
                        assertThat(e.getFirst().getGate()).isEqualTo("A1");
                        assertThat(e.getFirst().getCheckedInAt()).isEqualTo(firstScan);
                    });
            // The cancellation learnt before the restart still revokes the ticket (no Kafka replay here).
            assertThatThrownBy(() -> service.admit(new CheckInRequest(qr(app, 802, "TKT-REST-ART0-0002"), 7L, "A1")))
                    .isInstanceOfSatisfying(TicketRejectedException.class,
                            e -> assertThat(e.getReason()).isEqualTo(Reason.TICKET_REVOKED));

            // Kafka is back: the message kept across the restart is published, with the same eventId.
            assertThat(app.getBean(OutboxRelay.class).publishPending()).isEqualTo(1);
            assertThat(sent).extracting(OutboxEvent::getEventId).containsExactly(pendingEventId);
            assertThat(app.getBean(OutboxRelay.class).publishPending()).isZero();
        }
    }
}
