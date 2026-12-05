package com.ticketflow.notificationservice.service;

import com.ticketflow.notificationservice.entity.Notification;
import com.ticketflow.notificationservice.repository.NotificationRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class NotificationServiceImpl implements NotificationService {

    private final NotificationRepository repository;
    private final NotificationSender sender;

    public NotificationServiceImpl(
            NotificationRepository repository,
            NotificationSender sender
    ) {
        this.repository = repository;
        this.sender = sender;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Notification> findByRecipient(Long recipient) {
        return repository.findByRecipientOrderBySentAtDescIdDesc(recipient);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Notification> findById(Long id) {
        return repository.findById(id);
    }

    @Override
    public void notify(UUID eventId, Long recipient, String subject, String body) {
        if (repository.existsByEventId(eventId)) {
            return;
        }

        Notification notification = new Notification(
                eventId, recipient, sender.channel(), subject, body, Instant.now()
        );

        Notification saved;
        try {
            saved = repository.saveAndFlush(notification);
        } catch (DataIntegrityViolationException exception) {
            // A concurrent delivery may have saved the same event first.
            if (repository.existsByEventId(eventId)) {
                return;
            }
            throw exception;
        }

        sender.send(saved);
    }
}