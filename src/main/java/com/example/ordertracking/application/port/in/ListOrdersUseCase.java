package com.example.ordertracking.application.port.in;

import com.example.ordertracking.application.port.out.OrderSearchQuery;
import com.example.ordertracking.domain.model.Order;
import reactor.core.publisher.Flux;

public interface ListOrdersUseCase {
    Flux<Order> listOrders(OrderSearchQuery query);
}
