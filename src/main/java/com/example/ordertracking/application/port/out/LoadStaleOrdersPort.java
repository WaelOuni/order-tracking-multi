package com.example.ordertracking.application.port.out;

import com.example.ordertracking.domain.model.Order;
import reactor.core.publisher.Flux;

import java.time.Instant;

public interface LoadStaleOrdersPort {
    Flux<Order> findShippedBefore(Instant before);
}
