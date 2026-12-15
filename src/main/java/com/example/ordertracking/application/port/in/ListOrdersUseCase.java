package com.example.ordertracking.application.port.in;

import com.example.ordertracking.application.port.out.OrderSearchQuery;
import com.example.ordertracking.domain.model.Order;
import com.example.ordertracking.domain.model.OrderStatus;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;

public interface ListOrdersUseCase {
    Flux<Order> listOrders(OrderSearchQuery query);

    Mono<Map<OrderStatus, Long>> countByStatus();
}
