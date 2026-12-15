package com.example.ordertracking.adapter.in.rest;

import com.example.ordertracking.application.port.out.OrderSearchQuery;
import com.example.ordertracking.domain.model.OrderConflictException;
import com.example.ordertracking.domain.model.OrderNotFoundException;
import com.example.ordertracking.domain.model.OrderStatus;
import com.example.ordertracking.domain.model.Shipment;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.bind.support.WebExchangeBindException;
import org.springframework.web.server.ServerWebInputException;

@RestControllerAdvice
public class ApiExceptionHandler {
    @ExceptionHandler(OrderNotFoundException.class)
    public ProblemDetail missing(OrderNotFoundException ex) {
        return problem(HttpStatus.NOT_FOUND, "Resource not found", ex.getMessage());
    }

    @ExceptionHandler(OrderConflictException.class)
    public ProblemDetail conflict(OrderConflictException ex) {
        return problem(HttpStatus.CONFLICT, "Business rule violation", ex.getMessage());
    }

    @ExceptionHandler(Shipment.InvalidShipment.class)
    public ProblemDetail shipment(Shipment.InvalidShipment ex) {
        return problem(HttpStatus.BAD_REQUEST, "Invalid shipment", ex.getMessage());
    }

    @ExceptionHandler(OrderSearchQuery.InvalidFilter.class)
    public ProblemDetail filter(OrderSearchQuery.InvalidFilter ex) {
        return problem(HttpStatus.BAD_REQUEST, "Invalid filter", ex.getMessage());
    }

    @ExceptionHandler(WebExchangeBindException.class)
    public ProblemDetail validation(WebExchangeBindException ex) {
        var error = ex.getFieldError();
        String detail = error == null ? "Invalid input" : error.getField() + " " + error.getDefaultMessage();
        return problem(HttpStatus.BAD_REQUEST, "Invalid request", detail);
    }

    @ExceptionHandler(ServerWebInputException.class)
    public ProblemDetail input() {
        // Ne pas exposer les détails internes de décodage ou la charge utile envoyée.
        return problem(HttpStatus.BAD_REQUEST, "Invalid request",
                "Check JSON, query parameters and status " + java.util.Arrays.toString(OrderStatus.values()));
    }

    private ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        return problem;
    }
}
