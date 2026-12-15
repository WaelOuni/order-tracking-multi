package com.example.ordertracking.domain.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Un instantané immuable peut être partagé entre abonnés sans modifier leur historique. */
public record Order(String id, String customerId, OrderStatus status, Instant createdAt,
                    Instant updatedAt, List<TrackingEvent> history) {
    public Order {
        history = List.copyOf(history);
    }

    public static Order create(String id, String customerId, Instant now) {
        TrackingEvent created = new TrackingEvent(id, OrderStatus.CREATED.name(), now, "Order created", null);
        return new Order(id, customerId, OrderStatus.CREATED, now, now, List.of(created));
    }

    public Order transitionTo(OrderStatus target, Instant at, String note) {
        return transitionTo(target, at, note, null);
    }

    public Order transitionTo(OrderStatus target, Instant at, String note, Shipment shipment) {
        if (shipment != null && target != OrderStatus.SHIPPED) {
            throw new Shipment.InvalidShipment("Shipment details are only valid when shipping an order");
        }
        if (!status.canTransitionTo(target)) {
            throw new OrderConflictException("Invalid transition from " + status + " to " + target);
        }
        var events = new ArrayList<>(history);
        events.add(new TrackingEvent(id, target.name(), at, note, shipment));
        return new Order(id, customerId, target, createdAt, at, events);
    }
}
