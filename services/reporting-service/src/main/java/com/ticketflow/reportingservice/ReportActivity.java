package com.ticketflow.reportingservice;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.JsonNode;

@Entity
@Table(name = "report_activity", indexes = {
        @Index(columnList = "report_day"), @Index(columnList = "concert_id, booking_id")
})
class ReportActivity {
    @Id
    UUID messageId;
    @Column(nullable = false)
    String kind;
    @Column(name = "report_day", nullable = false)
    LocalDate day;
    @Column(name = "booking_id", nullable = false)
    long bookingId;
    @Column(name = "concert_id")
    Long concertId;
    int quantity;
    @Column(precision = 19, scale = 2)
    BigDecimal amount;
}

@Component
class ReportListener {
    private static final Logger log = LoggerFactory.getLogger(ReportListener.class);
    private static final Map<String, String> TYPES = Map.of(
            "ticketflow.booking.confirmed", "BookingConfirmed",
            "ticketflow.booking.cancelled", "BookingCancelled",
            "ticketflow.booking.expired", "BookingExpired",
            "ticketflow.payment.succeeded", "PaymentSucceeded",
            "ticketflow.payment.failed", "PaymentFailed",
            "ticketflow.ticket.issued", "TicketIssued",
            "ticketflow.ticket.checked-in", "TicketCheckedIn");

    private final JdbcClient sql;
    private final JsonMapper json;

    ReportListener(JdbcClient sql, JsonMapper json) {
        this.sql = sql;
        this.json = json;
    }

    @KafkaListener(topics = {"ticketflow.booking.confirmed", "ticketflow.booking.cancelled",
            "ticketflow.booking.expired", "ticketflow.payment.succeeded", "ticketflow.payment.failed",
            "ticketflow.ticket.issued", "ticketflow.ticket.checked-in"})
    void consume(ConsumerRecord<String, String> record) {
        Envelope event;
        try {
            event = json.readValue(record.value(), Envelope.class);
        } catch (JacksonException ex) {
            log.warn("Ignoring malformed report event from {}", record.topic());
            return;
        }
        String expectedType = TYPES.get(record.topic());
        if (event == null || event.eventId() == null || event.occurredAt() == null || event.eventVersion() != 1
                || expectedType == null || !expectedType.equals(event.eventType())
                || event.bookingId() < 1 || event.payload() == null || !event.payload().isObject()) {
            log.warn("Ignoring invalid report envelope from {}", record.topic());
            return;
        }

        boolean payment = expectedType.startsWith("Payment");
        JsonNode payload = event.payload();
        long concert = payload.path("eventId").asLong(0);
        int quantity = payload.path("quantity").asInt(0);
        JsonNode amount = payload.path("amount");
        if (!payment && concert < 1 || expectedType.equals("BookingConfirmed") && quantity < 1
                || payment && (!amount.isNumber() || amount.decimalValue().signum() < 0
                || payload.path("paymentId").asLong(0) < 1)
                || expectedType.equals("PaymentSucceeded") && !"APPROVED".equals(payload.path("status").asText())) {
            log.warn("Ignoring invalid report payload for {}", event.eventId());
            return;
        }
        try {
            sql.sql("""
                    insert into report_activity
                        (message_id, kind, report_day, booking_id, concert_id, quantity, amount)
                    values (:id, :kind, :day, :booking, :concert, :quantity, :amount)
                    """)
                    .param("id", event.eventId())
                    .param("kind", expectedType)
                    .param("day", event.occurredAt().atZone(ZoneOffset.UTC).toLocalDate())
                    .param("booking", event.bookingId())
                    .param("concert", payment ? null : concert, java.sql.Types.BIGINT)
                    .param("quantity", quantity)
                    .param("amount", payment ? amount.decimalValue() : null, java.sql.Types.DECIMAL)
                    .update();
        } catch (DuplicateKeyException duplicate) {
            log.debug("Ignoring replay of report event {}", event.eventId());
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Envelope(UUID eventId, String eventType, int eventVersion, Instant occurredAt, long bookingId,
                    JsonNode payload) {
    }
}

@FeignClient(name = "event-service", url = "${ticketflow.reporting.event-service-url:}")
interface EventCapacityClient {
    @GetMapping("/api/events/{eventId}")
    Capacity get(@PathVariable("eventId") long eventId);

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Capacity(int totalCapacity) {
    }
}

@RestController
class ReportController {
    private final JdbcClient sql;
    private final EventCapacityClient events;

    ReportController(JdbcClient sql, EventCapacityClient events) {
        this.sql = sql;
        this.events = events;
    }

    @GetMapping("/api/reports/sales")
    Sales sales(@RequestParam LocalDate from, @RequestParam LocalDate to) {
        if (to.isBefore(from)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid date range");
        List<DailySales> days = sql.sql("""
                select report_day,
                    count(case when kind = 'BookingConfirmed' then 1 end),
                    coalesce(sum(case when kind = 'PaymentSucceeded' then amount else 0 end), 0),
                    count(case when kind = 'TicketIssued' then 1 end),
                    count(case when kind = 'TicketCheckedIn' then 1 end)
                from report_activity where report_day between :from and :to
                group by report_day order by report_day
                """).param("from", from).param("to", to)
                .query((rs, row) -> new DailySales(rs.getObject(1, LocalDate.class), rs.getLong(2),
                        rs.getBigDecimal(3), rs.getLong(4), rs.getLong(5))).list();
        return new Sales(from, to, days.stream().mapToLong(DailySales::bookings).sum(),
                days.stream().map(DailySales::revenue).reduce(BigDecimal.ZERO, BigDecimal::add),
                days.stream().mapToLong(DailySales::ticketsIssued).sum(),
                days.stream().mapToLong(DailySales::checkins).sum(), days);
    }

    @GetMapping("/api/reports/occupancy")
    Occupancy occupancy(@RequestParam long eventId) {
        if (eventId < 1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid event ID");
        EventCapacityClient.Capacity event;
        try {
            event = events.get(eventId);
        } catch (RuntimeException ex) {
            if (ex instanceof feign.FeignException.NotFound || ex.getCause() instanceof feign.FeignException.NotFound) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found");
            }
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Event capacity unavailable", ex);
        }
        if (event == null || event.totalCapacity() < 1) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Event capacity unavailable");
        }
        long sold = sql.sql("""
                select coalesce(sum(quantity), 0) from (
                    select max(sale.quantity) as quantity
                    from report_activity sale
                    where sale.concert_id = :eventId and sale.kind = 'BookingConfirmed'
                      and not exists (select 1 from report_activity removed
                          where removed.concert_id = sale.concert_id and removed.booking_id = sale.booking_id
                            and removed.kind in ('BookingCancelled', 'BookingExpired'))
                    group by sale.booking_id
                ) active_bookings
                """).param("eventId", eventId).query(Long.class).single();
        long checkedIn = sql.sql("""
                select count(distinct booking_id) from report_activity
                where concert_id = :eventId and kind = 'TicketCheckedIn'
                """).param("eventId", eventId).query(Long.class).single();
        return new Occupancy(eventId, sold, event.totalCapacity(), checkedIn);
    }

    record DailySales(LocalDate date, long bookings, BigDecimal revenue, long ticketsIssued, long checkins) {
    }

    record Sales(LocalDate from, LocalDate to, long bookings, BigDecimal revenue, long ticketsIssued, long checkins,
                 List<DailySales> days) {
    }

    record Occupancy(long eventId, long sold, int capacity, long checkins) {
    }
}
