package com.example.ordertracking.adapter.out.kafka;

import com.example.ordertracking.application.port.out.OrderEvent;
import com.example.ordertracking.application.port.out.PublishOrderEventPort;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

@Component
public class KafkaOrderEventPublisher implements PublishOrderEventPort {
    private final KafkaTemplate<String, OrderEvent> kafka;
    private final String topic;

    public KafkaOrderEventPublisher(KafkaTemplate<String, OrderEvent> kafka,
                                    @Value("${app.kafka.order-status-topic}") String topic) {
        this.kafka = kafka;
        this.topic = topic;
    }

    @Override
    public Mono<Void> publishStatusChanged(OrderEvent event) {
        // Même si send retourne une future, l'accès initial aux métadonnées peut bloquer.
        // On isole cet appel puis on attend le résultat sans appeler get() ou join().
        return Mono.fromFuture(() -> kafka.send(topic, event.orderId(), event))
                .subscribeOn(Schedulers.boundedElastic())
                .then();
    }
}
