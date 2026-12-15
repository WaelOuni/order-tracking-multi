package com.example.ordertracking.batch;

import com.example.ordertracking.application.port.out.OrderEvent;
import com.example.ordertracking.application.port.out.OutboxPort;
import com.example.ordertracking.application.port.out.PublishOrderEventPort;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Component
public class OutboxRelay {
    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private final OutboxPort outbox;
    private final PublishOrderEventPort publisher;
    private final MeterRegistry metrics;

    public OutboxRelay(OutboxPort outbox, PublishOrderEventPort publisher, MeterRegistry metrics) {
        this.outbox = outbox;
        this.publisher = publisher;
        this.metrics = metrics;
    }

    @Scheduled(fixedDelayString = "${app.outbox.delay}")
    public Mono<Void> dispatch() {
        // Chaque passage traite au plus 100 messages. Une file vide arrête immédiatement la boucle.
        // Une seule réservation à la fois par réplica pour ne pas laisser expirer des baux en attente.
        return Flux.range(0, 100)
                .concatMap(i -> outbox.claimNext()
                        .flatMap(event -> deliver(event).thenReturn(true))
                        .defaultIfEmpty(false))
                .takeUntil(found -> !found)
                .then();
    }

    private Mono<Void> deliver(OrderEvent event) {
        return publisher.publishStatusChanged(event)
                .then(Mono.defer(() -> outbox.acknowledge(event)))
                .doOnSuccess(ignored -> metrics.counter("order.outbox.deliveries", "result", "success").increment())
                .onErrorResume(error -> {
                    // L'évènement demeure en tête et sera de nouveau éligible à l'expiration du bail.
                    metrics.counter("order.outbox.deliveries", "result", "failure").increment();
                    log.warn("Retry after lease expiry for event {} ({})", event.eventId(), error.getClass().getSimpleName());
                    return Mono.empty();
                });
    }
}
