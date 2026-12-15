package com.example.ordertracking.application.port.in;

import com.example.ordertracking.domain.model.Order;
import reactor.core.publisher.Mono;

public interface TrackOrderUseCase {
    Mono<Order> getById(String orderId);
}
