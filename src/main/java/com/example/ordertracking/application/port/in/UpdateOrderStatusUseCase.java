package com.example.ordertracking.application.port.in;

import com.example.ordertracking.domain.model.Order;
import com.example.ordertracking.domain.model.OrderStatus;
import com.example.ordertracking.domain.model.Shipment;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;

public interface UpdateOrderStatusUseCase {
    Mono<Order> updateStatus(String orderId, OrderStatus target, String note, Shipment shipment);

    Flux<PackingResult> packOrders(List<String> orderIds, String note);

    record PackingResult(String orderId, Outcome outcome) {
        public enum Outcome { PACKED, NOT_FOUND, CONFLICT }
    }
}
