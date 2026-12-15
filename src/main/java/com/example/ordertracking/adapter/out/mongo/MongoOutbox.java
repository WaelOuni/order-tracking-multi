package com.example.ordertracking.adapter.out.mongo;

import com.example.ordertracking.application.port.out.OrderEvent;
import com.example.ordertracking.application.port.out.OutboxPort;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.ReactiveMongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@Component
public class MongoOutbox implements OutboxPort {
    private final ReactiveMongoTemplate mongo;
    private final Duration lease;

    public MongoOutbox(ReactiveMongoTemplate mongo, @Value("${app.outbox.lease}") Duration lease) {
        if (!lease.isPositive()) {
            throw new IllegalArgumentException("app.outbox.lease must be positive");
        }
        this.mongo = mongo;
        this.lease = lease;
    }

    @Override
    public Mono<OrderEvent> claimNext() {
        return Mono.defer(() -> {
            Instant now = Instant.now();
            Query available = query(where("outbox.0").exists(true).and("nextAttemptAt").lte(now))
                    .with(Sort.by("nextAttemptAt", "_id"));
            // Une lecture suivie d'un update laisserait deux pods choisir le même évènement.
            // Le bail expire aussi en cas d'arrêt brutal, sans verrou à libérer manuellement.
            Update reserve = new Update().set("nextAttemptAt", now.plus(lease));
            return mongo.findAndModify(available, reserve, OrderDocument.class)
                    .map(document -> document.outbox().getFirst());
        });
    }

    @Override
    public Mono<Void> acknowledge(OrderEvent event) {
        // Si un autre pod a déjà acquitté cet envoi, ne jamais retirer le suivant.
        Query head = query(where("_id").is(event.orderId()).and("outbox.0.eventId").is(event.eventId()));
        Update remove = new Update().pop("outbox", Update.Position.FIRST).set("nextAttemptAt", Instant.now());
        return mongo.updateFirst(head, remove, OrderDocument.class).then();
    }
}
