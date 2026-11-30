package com.ticketflow.checkinservice.config;

import com.ticketflow.checkinservice.events.CheckInEventPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** {@code ticketflow.events.publisher=log}: no broker, the message is logged (ids only, never the qrPayload). */
@Configuration
class EventPublishingConfig {

    private static final Logger log = LoggerFactory.getLogger(EventPublishingConfig.class);

    @Bean
    @ConditionalOnProperty(name = "ticketflow.events.publisher", havingValue = "log")
    CheckInEventPublisher loggingCheckInEventPublisher() {
        return event -> log.info("[{} v{}] bookingId={} eventId={} ticketCode={} gate={} messageId={}",
                event.eventType(), event.eventVersion(), event.bookingId(), event.payload().eventId(),
                event.payload().ticketCode(), event.payload().gate(), event.eventId());
    }
}
