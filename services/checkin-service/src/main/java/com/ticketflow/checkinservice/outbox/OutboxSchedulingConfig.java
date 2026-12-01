package com.ticketflow.checkinservice.outbox;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Runs the relay in the background; tests set ticketflow.outbox.relay.enabled=false and call it directly. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "ticketflow.outbox.relay.enabled", havingValue = "true", matchIfMissing = true)
class OutboxSchedulingConfig {
}
