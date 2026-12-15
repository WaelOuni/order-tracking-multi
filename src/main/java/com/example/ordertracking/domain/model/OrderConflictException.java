package com.example.ordertracking.domain.model;

public final class OrderConflictException extends RuntimeException {
    public OrderConflictException(String message) {
        super(message);
    }
}
