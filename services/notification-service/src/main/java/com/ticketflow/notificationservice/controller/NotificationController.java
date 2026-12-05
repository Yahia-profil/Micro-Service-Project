package com.ticketflow.notificationservice.controller;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import com.ticketflow.notificationservice.dto.NotificationResponse;
import com.ticketflow.notificationservice.service.NotificationService;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;

import java.util.List;

@RestController
@ConditionalOnProperty(name = "ticketflow.demo.customer-api", havingValue = "true")
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService service;

    public NotificationController(NotificationService service) {
        this.service = service;
    }

    @GetMapping
    public List<NotificationResponse> findByRecipient(
            @RequestParam("recipient") @Positive Long recipient
    ) {
        return service.findByRecipient(recipient).stream()
                .map(NotificationResponse::from)
                .toList();
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> findById(@PathVariable("id") @Positive Long id) {
        var notification = service.findById(id);

        if (notification.isEmpty()) {
            ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                    HttpStatus.NOT_FOUND, "Notification not found"
            );
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(problem);
        }

        return ResponseEntity.ok(NotificationResponse.from(notification.get()));
    }

}
