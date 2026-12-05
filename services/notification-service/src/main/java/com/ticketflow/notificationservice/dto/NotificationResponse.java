package com.ticketflow.notificationservice.dto;

import com.ticketflow.notificationservice.entity.Notification;

import java.time.Instant;
import java.util.UUID;

public record NotificationResponse(
        Long id,
        UUID eventId,
        Long recipient,
        String channel,
        String subject,
        String body,
        Instant sentAt
) {
    public static NotificationResponse from(Notification notification) {
        return new NotificationResponse(
                notification.getId(),
                notification.getEventId(),
                notification.getRecipient(),
                notification.getChannel(),
                notification.getSubject(),
                notification.getBody(),
                notification.getSentAt()
        );
    }
}