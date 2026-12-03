package com.ticketflow.aiassistantservice.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketflow.aiassistantservice.dto.BookingSummary;
import com.ticketflow.aiassistantservice.dto.EventPageResponse;
import com.ticketflow.aiassistantservice.dto.EventSummary;
import feign.FeignException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.circuitbreaker.NoFallbackAvailableException;
import org.springframework.stereotype.Component;

@Component
public class ReadOnlyCatalogueBookingClient {

    private static final Logger log = LoggerFactory.getLogger(ReadOnlyCatalogueBookingClient.class);

    private final CatalogueClient catalogue;
    private final BookingLookupClient bookings;
    private final ObjectMapper objectMapper;
    private final boolean bookingLookupEnabled;

    public ReadOnlyCatalogueBookingClient(CatalogueClient catalogue, BookingLookupClient bookings,
                                          ObjectMapper objectMapper,
                                          @Value("${assistant.booking-lookup.enabled:false}") boolean bookingLookupEnabled) {
        this.catalogue = catalogue;
        this.bookings = bookings;
        this.objectMapper = objectMapper;
        this.bookingLookupEnabled = bookingLookupEnabled;
    }

    public List<EventSummary> searchEvents() {
        return fetchEventsPage(0, 20).content();
    }

    public EventPageResponse fetchEventsPage(int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, size);
        try {
            String rawBody = catalogue.events(safePage, safeSize);
            if (rawBody == null || rawBody.isBlank()) {
                return emptyPage(safePage, safeSize);
            }

            JsonNode root = objectMapper.readTree(rawBody);
            if (root.isArray()) {
                List<EventSummary> items = new ArrayList<>();
                for (JsonNode item : root) {
                    items.add(objectMapper.treeToValue(item, EventSummary.class));
                }
                return new EventPageResponse(items, 0, items.size(), items.size(), items.isEmpty() ? 0 : 1, true);
            }

            JsonNode contentNode = root.get("content");
            List<EventSummary> content = new ArrayList<>();
            if (contentNode != null && contentNode.isArray()) {
                for (JsonNode item : contentNode) {
                    content.add(objectMapper.treeToValue(item, EventSummary.class));
                }
            }

            int number = root.path("page").asInt(safePage);
            int pageSize = root.path("size").asInt(safeSize);
            long totalElements = root.path("totalElements").asLong(content.size());
            int totalPages = root.path("totalPages").asInt(content.isEmpty() ? 0 : 1);
            boolean last = totalPages == 0 || number >= totalPages - 1;

            return new EventPageResponse(content, number, pageSize, totalElements, totalPages, last);
        } catch (Exception ex) {
            log.warn("Unable to read paged events from event-service ({})", ex.getClass().getSimpleName());
            throw new IllegalStateException("Event service unavailable", ex);
        }
    }

    /**
     * Consultation d'une réservation désactivée tant que l'identité du demandeur
     * et la propriété de la réservation ne sont pas vérifiées côté serveur.
     */
    public Optional<BookingSummary> findBookingById(Long bookingId) {
        if (!bookingLookupEnabled) {
            log.debug("Booking lookup is disabled until requester identity and booking ownership are verified.");
            return Optional.empty();
        }
        if (bookingId == null || bookingId <= 0) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(bookings.byId(bookingId));
        } catch (FeignException | NoFallbackAvailableException ex) {
            if (ex instanceof FeignException.NotFound || ex.getCause() instanceof FeignException.NotFound) {
                return Optional.empty();
            }
            throw new IllegalStateException("Booking service unavailable", ex);
        }
    }

    private EventPageResponse emptyPage(int page, int size) {
        return new EventPageResponse(Collections.emptyList(), page, size, 0L, 0, true);
    }
}
