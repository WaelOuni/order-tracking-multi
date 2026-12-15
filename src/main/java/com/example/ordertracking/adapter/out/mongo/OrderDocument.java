package com.example.ordertracking.adapter.out.mongo;

import com.example.ordertracking.application.port.out.OrderEvent;
import com.example.ordertracking.domain.model.Order;
import com.example.ordertracking.domain.model.OrderStatus;
import com.example.ordertracking.domain.model.TrackingEvent;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;

/** Le format des commandes existantes reste lisible même si les deux derniers champs sont absents. */
@Document("orders")
record OrderDocument(@Id String id, String customerId, String status, Instant createdAt, Instant updatedAt,
                     List<TrackingEvent> history, List<OrderEvent> outbox, Instant nextAttemptAt) {
    static OrderDocument initial(Order order) {
        return new OrderDocument(order.id(), order.customerId(), order.status().name(),
                order.createdAt(), order.updatedAt(), order.history(), List.of(OrderEvent.from(order)), Instant.now());
    }

    Order toDomain() {
        return new Order(id, customerId, OrderStatus.valueOf(status), createdAt, updatedAt, history);
    }
}
