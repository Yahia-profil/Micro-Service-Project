package com.ticketflow.notificationservice.service;

import com.ticketflow.notificationservice.entity.Notification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
        name = "notification.channel",
        havingValue = "log",
        matchIfMissing = true
)
public class LogNotificationSender implements NotificationSender {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(LogNotificationSender.class);

    @Override
    public String channel() {
        return "log";
    }

    @Override
    public void send(Notification notification) {
        LOGGER.info("Simulated notification sent: id={}, eventId={}, subject={}",
                notification.getId(), notification.getEventId(), notification.getSubject());
    }
}