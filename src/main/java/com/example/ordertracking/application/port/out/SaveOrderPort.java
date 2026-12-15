package com.example.ordertracking.application.port.out;

import com.example.ordertracking.domain.model.Order;
import com.example.ordertracking.domain.model.OrderStatus;
import reactor.core.publisher.Mono;

/** Chaque écriture réussie doit conserver l'évènement à publier dans la même opération. */
public interface SaveOrderPort {
    Mono<Order> insert(Order order);

    /** Échoue en cas de concurrence si le statut lu a déjà changé. */
    Mono<Order> update(Order order, OrderStatus expectedStatus);
}
