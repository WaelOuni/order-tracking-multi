package com.example.ordertracking.batch;

import com.example.ordertracking.application.service.OrderTrackingService;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
public class StaleOrderCompletionJob {
    private final OrderTrackingService service;
    private final MeterRegistry metrics;

    public StaleOrderCompletionJob(OrderTrackingService service, MeterRegistry metrics) {
        this.service = service;
        this.metrics = metrics;
    }

    @Scheduled(cron = "${app.jobs.stale-order-completion-cron}", zone = "UTC")
    public Mono<Void> execute() {
        return service.autoCompleteDeliveredForStaleShippedOrders()
                .doOnNext(n -> metrics.counter("order.batch.stale.completed", "result", "success").increment(n))
                .doOnError(e -> metrics.counter("order.batch.stale.failures").increment())
                .then();
    }
}
