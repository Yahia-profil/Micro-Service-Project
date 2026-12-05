package com.ticketflow.notificationservice.service;

import com.ticketflow.notificationservice.entity.Notification;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface NotificationService {

    List<Notification> findByRecipient(Long recipient);

    Optional<Notification> findById(Long id);

    void notify(UUID eventId, Long recipient, String subject, String body);
}