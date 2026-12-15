package com.example.ordertracking.application.port.out;

import com.example.ordertracking.domain.model.Order;
import com.example.ordertracking.domain.model.OrderStatus;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;

public interface SearchOrdersPort {
    Flux<Order> findAll(OrderSearchQuery query);

    Mono<Map<OrderStatus, Long>> countByStatus();
}
