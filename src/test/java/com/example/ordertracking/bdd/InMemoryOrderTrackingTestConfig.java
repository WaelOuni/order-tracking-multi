package com.example.ordertracking.bdd;

import com.example.ordertracking.application.port.out.LoadOrderPort;
import com.example.ordertracking.application.port.out.LoadStaleOrdersPort;
import com.example.ordertracking.application.port.out.OrderSearchQuery;
import com.example.ordertracking.application.port.out.SaveOrderPort;
import com.example.ordertracking.application.port.out.SearchOrdersPort;
import com.example.ordertracking.domain.model.Order;
import com.example.ordertracking.domain.model.OrderConflictException;
import com.example.ordertracking.domain.model.OrderStatus;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@TestConfiguration(proxyBeanMethods = false)
class InMemoryOrderTrackingTestConfig {

    @Bean
    Clock clock() {
        return Clock.fixed(Instant.parse("2026-02-01T10:00:00Z"), ZoneOffset.UTC);
    }

    @Bean
    InMemoryOrderStore inMemoryOrderStore() {
        return new InMemoryOrderStore();
    }

    // Chaque version enregistrée représente une écriture à publier. La livraison
    // des événements par le broker est vérifiée séparément en intégration.
    static class InMemoryOrderStore implements LoadOrderPort, SaveOrderPort, LoadStaleOrdersPort, SearchOrdersPort {
        private final Map<String, List<Order>> versions = new ConcurrentHashMap<>();

        void clear() {
            versions.clear();
        }

        List<OrderStatus> pendingStatuses(String id) {
            return versions.getOrDefault(id, List.of()).stream().map(Order::status).toList();
        }

        @Override
        public Mono<Order> findById(String orderId) {
            return Mono.fromSupplier(() -> versions.get(orderId)).map(List::getLast);
        }

        @Override
        public Mono<Order> insert(Order order) {
            // Le double doit lui aussi attendre l'abonnement avant d'écrire.
            return Mono.fromSupplier(() -> {
                if (versions.putIfAbsent(order.id(), List.of(order)) != null) {
                    throw new OrderConflictException("Order already exists: " + order.id());
                }
                return order;
            });
        }

        @Override
        public Mono<Order> update(Order order, OrderStatus expectedStatus) {
            return Mono.fromSupplier(() -> versions.compute(order.id(), (id, previous) -> {
                if (previous == null || previous.getLast().status() != expectedStatus) {
                    throw new OrderConflictException("Concurrent update: " + id);
                }
                var next = new ArrayList<>(previous);
                next.add(order);
                return List.copyOf(next);
            }).getLast());
        }

        @Override
        public Mono<Map<OrderStatus, Long>> countByStatus() {
            return Mono.fromSupplier(() -> versions.values().stream().map(List::getLast)
                    .collect(java.util.stream.Collectors.groupingBy(Order::status, java.util.stream.Collectors.counting())));
        }

        @Override
        public Flux<Order> findAll(OrderSearchQuery query) {
            // Ce scénario porte sur le statut. Les filtres combinés, le tri et
            // la pagination sont exercés sur le vrai moteur MongoDB en intégration.
            return Flux.fromIterable(versions.values()).map(List::getLast)
                    .filter(order -> query.status() == null || order.status().name().equals(query.status()));
        }

        @Override
        public Flux<Order> findShippedBefore(Instant before) {
            return Flux.fromIterable(versions.values()).map(List::getLast)
                    .filter(order -> order.status() == OrderStatus.SHIPPED && order.updatedAt().isBefore(before));
        }
    }
}
