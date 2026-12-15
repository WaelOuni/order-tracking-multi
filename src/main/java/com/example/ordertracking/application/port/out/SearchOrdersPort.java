package com.example.ordertracking.application.port.out;

import com.example.ordertracking.domain.model.Order;
import reactor.core.publisher.Flux;

public interface SearchOrdersPort {
    Flux<Order> findAll(OrderSearchQuery query);
}
