package com.example.ordertracking.application.port.out;

import com.example.ordertracking.domain.model.OrderStatus;

import java.time.Instant;
import java.util.Locale;
import java.util.Set;

public record OrderSearchQuery(String orderIdContains, String customerIdContains, String status,
                               Instant updatedFrom, Instant updatedTo, int page, int size,
                               String sortBy, String sortDir) {
    public OrderSearchQuery {
        page = Math.max(page, 0);
        size = size <= 0 ? 50 : Math.min(size, 500);
        sortBy = sortBy == null || sortBy.isBlank() ? "updatedAt" : sortBy;
        sortDir = sortDir == null || sortDir.isBlank() ? "desc" : sortDir.toLowerCase(Locale.ROOT);
        // Aucun nom de champ arbitraire ne doit devenir une instruction de tri Mongo.
        if (!Set.of("updatedAt", "createdAt").contains(sortBy) || !Set.of("asc", "desc").contains(sortDir)) {
            throw new InvalidFilter("Expected createdAt or updatedAt and asc or desc");
        }
        if (updatedFrom != null && updatedTo != null && updatedFrom.isAfter(updatedTo)) {
            throw new InvalidFilter("updatedFrom must be before or equal to updatedTo");
        }
        if (status == null || status.isBlank()) {
            status = null;
        } else {
            try {
                status = OrderStatus.valueOf(status.trim().toUpperCase(Locale.ROOT)).name();
            } catch (IllegalArgumentException ex) {
                throw new InvalidFilter("Unknown order status");
            }
        }
    }

    public static final class InvalidFilter extends RuntimeException {
        public InvalidFilter(String message) {
            super(message);
        }
    }
}
