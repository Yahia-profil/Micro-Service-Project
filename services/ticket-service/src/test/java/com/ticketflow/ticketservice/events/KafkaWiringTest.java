package com.ticketflow.ticketservice.events;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** Default configuration (no ticketflow.events.publisher): messages go to Kafka. No broker is contacted. */
@SpringBootTest(properties = "ticketflow.events.publisher=kafka")
class KafkaWiringTest {

    @Autowired
    TicketEventPublisher publisher;

    @Test
    void theKafkaPublisherIsUsedByDefault() {
        assertThat(publisher).isInstanceOf(KafkaTicketEventPublisher.class);
    }
}
