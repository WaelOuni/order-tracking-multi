package com.example.ordertracking.adapter.out.mongo;

import com.example.ordertracking.application.port.out.LoadOrderPort;
import com.example.ordertracking.application.port.out.LoadStaleOrdersPort;
import com.example.ordertracking.application.port.out.OrderEvent;
import com.example.ordertracking.application.port.out.OrderSearchQuery;
import com.example.ordertracking.application.port.out.SaveOrderPort;
import com.example.ordertracking.application.port.out.SearchOrdersPort;
import com.example.ordertracking.domain.model.Order;
import com.example.ordertracking.domain.model.OrderConflictException;
import com.example.ordertracking.domain.model.OrderStatus;
import org.bson.Document;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.ReactiveMongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Map;
import java.util.regex.Pattern;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@Component
public class OrderMongoAdapter implements LoadOrderPort, SaveOrderPort, LoadStaleOrdersPort, SearchOrdersPort {
    private final ReactiveMongoTemplate mongo;

    public OrderMongoAdapter(ReactiveMongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public Mono<Order> findById(String orderId) {
        return mongo.findById(orderId, OrderDocument.class).map(OrderDocument::toDomain);
    }

    @Override
    public Mono<Order> insert(Order order) {
        return mongo.insert(OrderDocument.initial(order))
                .map(OrderDocument::toDomain)
                .onErrorMap(DuplicateKeyException.class,
                        ex -> new OrderConflictException("Order already exists: " + order.id()));
    }

    @Override
    public Mono<Order> update(Order order, OrderStatus expectedStatus) {
        // Le graphe métier ne comporte aucun cycle. Le statut lu sert donc de verrou optimiste.
        Query unchanged = query(where("_id").is(order.id()).and("status").is(expectedStatus.name()));
        Update change = new Update()
                .set("status", order.status().name())
                .set("updatedAt", order.updatedAt())
                .push("history", order.history().getLast())
                .push("outbox", OrderEvent.from(order))
                // Initialise les anciens documents et préserve tout bail encore actif.
                .max("nextAttemptAt", Instant.now());
        return mongo.updateFirst(unchanged, change, OrderDocument.class)
                .flatMap(result -> result.getMatchedCount() == 1
                        ? Mono.just(order)
                        : Mono.error(new OrderConflictException("Order has changed: " + order.id())));
    }

    @Override
    public Flux<Order> findShippedBefore(Instant before) {
        Query stale = query(where("status").is(OrderStatus.SHIPPED.name()).and("updatedAt").lt(before));
        return mongo.find(stale, OrderDocument.class).map(OrderDocument::toDomain);
    }

    @Override
    public Mono<Map<OrderStatus, Long>> countByStatus() {
        // Une seule agrégation sur toutes les commandes, sans transférer les historiques.
        var counts = Aggregation.newAggregation(Aggregation.group("status").count().as("count"));
        return mongo.aggregate(counts, OrderDocument.class, Document.class)
                .collectMap(row -> OrderStatus.valueOf(row.getString("_id")),
                        row -> ((Number) row.get("count")).longValue());
    }

    @Override
    public Flux<Order> findAll(OrderSearchQuery filters) {
        Query search = new Query();
        if (filters.orderIdContains() != null && !filters.orderIdContains().isBlank()) {
            // Les anciens @Id de 24 chiffres hexadécimaux ont pu devenir des ObjectId BSON.
            Document match = new Document("input", new Document("$toString", "$_id"))
                    .append("regex", Pattern.quote(filters.orderIdContains())).append("options", "i");
            search.addCriteria(Criteria.expr(() -> new Document("$regexMatch", match)));
        }
        if (filters.customerIdContains() != null && !filters.customerIdContains().isBlank()) {
            search.addCriteria(where("customerId").regex(Pattern.quote(filters.customerIdContains()), "i"));
        }
        if (filters.status() != null) {
            search.addCriteria(where("status").is(filters.status()));
        }
        if (filters.updatedFrom() != null || filters.updatedTo() != null) {
            Criteria range = where("updatedAt");
            if (filters.updatedFrom() != null) {
                range.gte(filters.updatedFrom());
            }
            if (filters.updatedTo() != null) {
                range.lte(filters.updatedTo());
            }
            search.addCriteria(range);
        }

        // _id départage les dates égales, y compris si plusieurs écritures ont lieu à la même ms.
        search.with(Sort.by(Sort.Direction.fromString(filters.sortDir()), filters.sortBy(), "_id"))
                .skip((long) filters.page() * filters.size())
                .limit(filters.size());
        return mongo.find(search, OrderDocument.class).map(OrderDocument::toDomain);
    }
}
