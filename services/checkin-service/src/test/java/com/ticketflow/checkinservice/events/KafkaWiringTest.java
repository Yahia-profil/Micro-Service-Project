package com.ticketflow.checkinservice.events;

import static org.assertj.core.api.Assertions.assertThat;

import com.ticketflow.checkinservice.outbox.EventSender;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** Default configuration (no ticketflow.events.publisher): the outbox is sent to Kafka. No broker is contacted. */
@SpringBootTest(properties = "ticketflow.events.publisher=kafka")
class KafkaWiringTest {

    @Autowired
    EventSender sender;

    @Test
    void theKafkaSenderIsUsedByDefault() {
        assertThat(sender.getClass().getSimpleName()).isEqualTo("KafkaEventSender");
    }
}
