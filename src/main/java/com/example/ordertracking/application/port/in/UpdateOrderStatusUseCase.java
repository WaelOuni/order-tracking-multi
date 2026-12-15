package com.example.ordertracking.application.port.in;

import com.example.ordertracking.domain.model.Order;
import com.example.ordertracking.domain.model.OrderStatus;
import reactor.core.publisher.Mono;

public interface UpdateOrderStatusUseCase {
    Mono<Order> updateStatus(String orderId, OrderStatus target, String note);
}
