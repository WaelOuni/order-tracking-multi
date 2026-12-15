package com.example.ordertracking.application.port.out;

import reactor.core.publisher.Mono;

public interface PublishOrderEventPort {
    Mono<Void> publishStatusChanged(OrderEvent event);
}
