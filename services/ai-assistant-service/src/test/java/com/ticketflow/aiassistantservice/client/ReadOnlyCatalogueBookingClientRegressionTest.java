package com.ticketflow.aiassistantservice.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketflow.aiassistantservice.dto.BookingSummary;
import com.ticketflow.aiassistantservice.dto.EventPageResponse;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ReadOnlyCatalogueBookingClientRegressionTest {

    @Test
    void fetchEventsPageShouldParseRealPaginatedResponse() {

        String pagedJson = """
                {
                  "content": [
                    {
                      "id": 101,
                      "title": "Casablanca Tech Summit",
                      "city": "Casablanca",
                      "availableCapacity": 45
                    },
                    {
                      "id": 102,
                      "title": "Rabat Jazz Night",
                      "city": "Rabat",
                      "availableCapacity": 12
                    }
                  ],
                  "page": 0,
                  "size": 20,
                  "totalElements": 2,
                  "totalPages": 1
                }
                """;

        CatalogueClient catalogue = mock(CatalogueClient.class);
        when(catalogue.events(0, 20)).thenReturn(pagedJson);
        ReadOnlyCatalogueBookingClient client = new ReadOnlyCatalogueBookingClient(
                catalogue, mock(BookingLookupClient.class), new ObjectMapper(), false);

        EventPageResponse page = client.fetchEventsPage(0, 20);

        assertEquals(2, page.content().size());
        assertEquals("Casablanca Tech Summit", page.content().get(0).title());
        assertEquals(45, page.content().getFirst().availableCapacity());
        assertEquals(0, page.number());
        assertEquals(20, page.size());
        assertEquals(2L, page.totalElements());
        assertEquals(1, page.totalPages());
        assertTrue(page.last());
    }

    @Test
    void findBookingByIdShouldStayDisabledByDefaultForPrivacy() {
        BookingLookupClient bookings = mock(BookingLookupClient.class);
        ReadOnlyCatalogueBookingClient client = new ReadOnlyCatalogueBookingClient(
                mock(CatalogueClient.class), bookings, new ObjectMapper(), false);

        Optional<BookingSummary> result = client.findBookingById(999L);

        assertFalse(result.isPresent());
        verifyNoInteractions(bookings);
    }
}
