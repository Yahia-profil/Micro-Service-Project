package com.ticketflow.invoiceservice;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Persistable;
import org.springframework.http.HttpStatus;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

@Entity
@Table(name = "invoices")
class Invoice implements Persistable<Long> {
    @Id
    Long paymentId;
    @Column(nullable = false)
    Long bookingId;
    @Column(nullable = false)
    Long customerId;
    @Column(nullable = false, unique = true)
    String number;
    @Column(nullable = false, precision = 19, scale = 2)
    BigDecimal amount;
    @Column(nullable = false)
    Instant issuedAt;
    @Transient
    private boolean newInvoice = true;

    protected Invoice() {
    }

    Invoice(PaymentSucceeded event) {
        var payload = event.payload();
        paymentId = payload.paymentId();
        bookingId = event.bookingId();
        customerId = payload.customerId();
        amount = payload.amount();
        issuedAt = event.occurredAt();
        number = String.format(Locale.ROOT, "INV-%04d-%06d", issuedAt.atZone(ZoneOffset.UTC).getYear(), paymentId);
    }

    @Override
    public Long getId() {
        return paymentId;
    }

    @Override
    public boolean isNew() {
        return newInvoice;
    }

    @PostLoad
    @PostPersist
    void markStored() {
        newInvoice = false;
    }

    boolean matches(Invoice other) {
        return bookingId.equals(other.bookingId) && customerId.equals(other.customerId)
                && amount.compareTo(other.amount) == 0;
    }

    InvoiceView view() {
        return new InvoiceView(paymentId, paymentId, bookingId, customerId, number, amount, issuedAt);
    }
}

record InvoiceView(Long id, Long paymentId, Long bookingId, Long customerId, String number,
                   BigDecimal amount, Instant issuedAt) {
}

interface InvoiceRepository extends JpaRepository<Invoice, Long> {
    List<Invoice> findByBookingIdOrderByPaymentId(Long bookingId);
    List<Invoice> findByCustomerIdOrderByPaymentId(Long customerId);
    List<Invoice> findByBookingIdAndCustomerIdOrderByPaymentId(Long bookingId, Long customerId);
}

@JsonIgnoreProperties(ignoreUnknown = true)
record PaymentSucceeded(@NotNull UUID eventId, String eventType, int eventVersion, @NotNull Instant occurredAt,
                        @NotNull @Positive Long bookingId, @Valid @NotNull Payload payload) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Payload(@NotNull @Positive Long paymentId, @NotNull @Positive Long customerId,
                   @NotNull @DecimalMin("0.00") BigDecimal amount, String status) {
    }
}

@Component
class InvoiceListener {
    private static final Logger log = LoggerFactory.getLogger(InvoiceListener.class);
    private final InvoiceRepository invoices;
    private final JsonMapper json;
    private final Validator validator;

    InvoiceListener(InvoiceRepository invoices, JsonMapper json, Validator validator) {
        this.invoices = invoices;
        this.json = json;
        this.validator = validator;
    }

    @KafkaListener(topics = "ticketflow.payment.succeeded")
    void receive(String message) {
        PaymentSucceeded event;
        try {
            event = json.readValue(message, PaymentSucceeded.class);
        } catch (JacksonException ex) {
            log.warn("Ignoring malformed PaymentSucceeded message");
            return;
        }
        if (event == null || !validator.validate(event).isEmpty() || event.eventVersion() != 1
                || !"PaymentSucceeded".equals(event.eventType()) || !"APPROVED".equals(event.payload().status())) {
            log.warn("Ignoring invalid PaymentSucceeded message");
            return;
        }
        Invoice candidate = new Invoice(event);
        Invoice existing = invoices.findById(candidate.paymentId).orElse(null);
        if (existing == null) {
            try {
                // A concurrent first delivery may have inserted the same payment.
                invoices.saveAndFlush(candidate);
                return;
            } catch (DataIntegrityViolationException ex) {
                existing = invoices.findById(candidate.paymentId).orElseThrow(() -> ex);
            }
        }
        if (!existing.matches(candidate)) {
            log.warn("Conflicting replay ignored for payment {}", candidate.paymentId);
        }
    }
}

@RestController
class InvoiceController {
    private final InvoiceRepository invoices;

    InvoiceController(InvoiceRepository invoices) {
        this.invoices = invoices;
    }

    @GetMapping("/api/invoices/{id}")
    InvoiceView get(@PathVariable long id) {
        return invoices.findById(id).map(Invoice::view)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Invoice not found"));
    }

    @GetMapping("/api/invoices")
    List<InvoiceView> list(@RequestParam(required = false) Long bookingId,
                           @RequestParam(required = false) Long customerId) {
        if (bookingId == null && customerId == null || bookingId != null && bookingId < 1
                || customerId != null && customerId < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A positive bookingId or customerId is required");
        }
        List<Invoice> result;
        if (bookingId == null) {
            result = invoices.findByCustomerIdOrderByPaymentId(customerId);
        } else if (customerId == null) {
            result = invoices.findByBookingIdOrderByPaymentId(bookingId);
        } else {
            result = invoices.findByBookingIdAndCustomerIdOrderByPaymentId(bookingId, customerId);
        }
        return result.stream().map(Invoice::view).toList();
    }
}
