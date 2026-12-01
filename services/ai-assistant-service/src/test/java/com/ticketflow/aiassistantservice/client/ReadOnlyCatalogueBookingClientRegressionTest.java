package com.ticketflow.aiassistantservice.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketflow.aiassistantservice.dto.BookingSummary;
import com.ticketflow.aiassistantservice.dto.EventPageResponse;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class ReadOnlyCatalogueBookingClientRegressionTest {

    @Test
    void fetchEventsPageShouldParseRealPaginatedResponse() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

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

        server.expect(requestTo("http://localhost:8081/api/events?page=0&size=20"))
                .andRespond(withSuccess(pagedJson, MediaType.APPLICATION_JSON));

        ReadOnlyCatalogueBookingClient client = new ReadOnlyCatalogueBookingClient(
                builder,
                new ObjectMapper(),
                "http://localhost:8081",
                "http://localhost:8082",
                false
        );

        EventPageResponse page = client.fetchEventsPage(0, 20);

        assertEquals(2, page.content().size());
        assertEquals("Casablanca Tech Summit", page.content().get(0).title());
        assertEquals(45, page.content().getFirst().availableCapacity());
        assertEquals(0, page.number());
        assertEquals(20, page.size());
        assertEquals(2L, page.totalElements());
        assertEquals(1, page.totalPages());
        assertTrue(page.last());
        server.verify();
    }

    @Test
    void findBookingByIdShouldStayDisabledByDefaultForPrivacy() {
        RestClient.Builder builder = RestClient.builder();
        ReadOnlyCatalogueBookingClient client = new ReadOnlyCatalogueBookingClient(
                builder,
                new ObjectMapper(),
                "http://localhost:8081",
                "http://localhost:8082",
                false
        );

        Optional<BookingSummary> result = client.findBookingById(999L);

        assertFalse(result.isPresent());
    }
}
