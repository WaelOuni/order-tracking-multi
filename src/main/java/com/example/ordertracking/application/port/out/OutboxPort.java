package com.example.ordertracking.application.port.out;

import reactor.core.publisher.Mono;

public interface OutboxPort {
    /** Réserve la tête d'une file disponible. Mono.empty() indique qu'il n'y a rien à faire. */
    Mono<OrderEvent> claimNext();

    Mono<Void> acknowledge(OrderEvent event);
}
