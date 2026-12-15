package com.example.ordertracking.application.port.out;

import com.example.ordertracking.domain.model.Order;

import java.time.Instant;
import java.util.UUID;

/** L'identifiant est fixé à l'écriture et reste identique lors des tentatives de livraison. */
public record OrderEvent(String orderId, String customerId, String status, Instant updatedAt,
                         String eventId, int sequence) {
    public static OrderEvent from(Order order) {
        return new OrderEvent(order.id(), order.customerId(), order.status().name(),
                order.updatedAt(), UUID.randomUUID().toString(), order.history().size());
    }
}
