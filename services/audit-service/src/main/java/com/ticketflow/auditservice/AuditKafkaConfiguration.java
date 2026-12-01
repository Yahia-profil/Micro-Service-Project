package com.ticketflow.auditservice;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
class AuditKafkaConfiguration {
    private static final Logger LOG = LoggerFactory.getLogger(AuditKafkaConfiguration.class);

    @Bean
    DefaultErrorHandler auditErrorHandler() {
        return new DefaultErrorHandler((record, failure) ->
                LOG.error("Audit event needs manual replay at {}-{} offset {}", record.topic(),
                        record.partition(), record.offset()), new FixedBackOff(1000, 2));
    }
}
