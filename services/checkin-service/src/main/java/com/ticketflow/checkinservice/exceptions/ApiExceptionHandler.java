package com.ticketflow.checkinservice.exceptions;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * RFC 9457 problem responses; validation errors (400) are handled by the parent class. Every refusal
 * of a scan carries a {@code reason} (INVALID_TICKET, WRONG_EVENT, ALREADY_CHECKED_IN).
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler(TicketRejectedException.class)
    ProblemDetail rejected(TicketRejectedException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(ex.getReason().status(), ex.getMessage());
        problem.setTitle("Ticket rejected");
        problem.setProperty("reason", ex.getReason().name());
        return problem;
    }

    @ExceptionHandler(AlreadyCheckedInException.class)
    ProblemDetail alreadyCheckedIn(AlreadyCheckedInException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
        problem.setTitle("Ticket already used");
        problem.setProperty("reason", "ALREADY_CHECKED_IN");
        problem.setProperty("checkedInAt", ex.getFirst().getCheckedInAt());
        problem.setProperty("gate", ex.getFirst().getGate());
        return problem;
    }

    @ExceptionHandler(CheckInNotFoundException.class)
    ProblemDetail notFound(CheckInNotFoundException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
    }
}
