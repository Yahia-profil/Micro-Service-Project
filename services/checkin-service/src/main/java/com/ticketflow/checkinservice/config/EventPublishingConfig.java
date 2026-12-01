package com.ticketflow.checkinservice.config;

import com.ticketflow.checkinservice.outbox.EventSender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** {@code ticketflow.events.publisher=log}: no broker, the outbox message is logged (ids only, never the qrPayload). */
@Configuration
class EventPublishingConfig {

    private static final Logger log = LoggerFactory.getLogger(EventPublishingConfig.class);

    @Bean
    @ConditionalOnProperty(name = "ticketflow.events.publisher", havingValue = "log")
    EventSender loggingEventSender() {
        return event -> log.info("[{}] {} key={} eventId={}", event.getTopic(), event.getEventType(),
                event.getMessageKey(), event.getEventId());
    }
}
