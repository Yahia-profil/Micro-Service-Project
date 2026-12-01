package com.ticketflow.checkinservice.controllers;

import com.ticketflow.checkinservice.dto.CheckInRequest;
import com.ticketflow.checkinservice.dto.CheckInResponse;
import com.ticketflow.checkinservice.service.CheckInService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * POST: 201 = admitted; 400 = invalid request or forged/unreadable QR (reason INVALID_TICKET);
 * 409 = already used (ALREADY_CHECKED_IN) or booking cancelled (TICKET_REVOKED); 422 = genuine ticket for
 * another event (WRONG_EVENT). Errors are application/problem+json.
 * <p>
 * LOCAL DEMO ONLY ("local" profile): admitting a ticket must be reserved to gate agents and the entry
 * lists to staff, and nothing checks the caller's role yet. Without the profile the controller does not
 * exist and the paths answer 404. Activation conditions behind the Gateway: README, "Contrôle des accès".
 */
@RestController
@Profile("local")
@RequestMapping("/api/checkins")
public class CheckInController {

    private final CheckInService service;

    public CheckInController(CheckInService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    CheckInResponse checkIn(@Valid @RequestBody CheckInRequest request) {
        return CheckInResponse.from(service.admit(request));
    }

    @GetMapping(params = "eventId")
    List<CheckInResponse> byEvent(@RequestParam @Positive Long eventId) {
        return service.byEvent(eventId).stream().map(CheckInResponse::from).toList();
    }

    @GetMapping("/{ticketCode}")
    CheckInResponse byTicketCode(@PathVariable String ticketCode) {
        return CheckInResponse.from(service.byTicketCode(ticketCode));
    }
}
