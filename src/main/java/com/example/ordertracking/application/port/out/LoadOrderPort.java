package com.example.ordertracking.application.port.out;

import com.example.ordertracking.domain.model.Order;
import reactor.core.publisher.Mono;

public interface LoadOrderPort {
    Mono<Order> findById(String orderId);
}
