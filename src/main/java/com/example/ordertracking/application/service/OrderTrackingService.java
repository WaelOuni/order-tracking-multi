package com.example.ordertracking.application.service;

import com.example.ordertracking.application.port.in.ListOrdersUseCase;
import com.example.ordertracking.application.port.in.RegisterOrderUseCase;
import com.example.ordertracking.application.port.in.TrackOrderUseCase;
import com.example.ordertracking.application.port.in.UpdateOrderStatusUseCase;
import com.example.ordertracking.application.port.out.LoadOrderPort;
import com.example.ordertracking.application.port.out.LoadStaleOrdersPort;
import com.example.ordertracking.application.port.out.OrderSearchQuery;
import com.example.ordertracking.application.port.out.SaveOrderPort;
import com.example.ordertracking.application.port.out.SearchOrdersPort;
import com.example.ordertracking.domain.model.Order;
import com.example.ordertracking.domain.model.OrderConflictException;
import com.example.ordertracking.domain.model.OrderNotFoundException;
import com.example.ordertracking.domain.model.OrderStatus;
import com.example.ordertracking.domain.model.Shipment;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

@Service
public class OrderTrackingService implements RegisterOrderUseCase, TrackOrderUseCase,
        UpdateOrderStatusUseCase, ListOrdersUseCase {
    private final LoadOrderPort reader;
    private final SaveOrderPort writer;
    private final LoadStaleOrdersPort staleOrders;
    private final SearchOrdersPort search;
    private final Clock clock;

    public OrderTrackingService(LoadOrderPort reader, SaveOrderPort writer,
                                LoadStaleOrdersPort staleOrders, SearchOrdersPort search, Clock clock) {
        this.reader = reader;
        this.writer = writer;
        this.staleOrders = staleOrders;
        this.search = search;
        this.clock = clock;
    }

    @Override
    public Mono<Order> register(String orderId, String customerId) {
        // defer repousse l'horodatage et l'écriture au moment de la souscription.
        // L'unicité est garantie par insert, même si deux requêtes arrivent ensemble.
        return Mono.defer(() -> writer.insert(Order.create(orderId, customerId, clock.instant())));
    }

    @Override
    public Mono<Order> getById(String orderId) {
        return reader.findById(orderId)
                .switchIfEmpty(Mono.error(() -> new OrderNotFoundException(orderId)));
    }

    @Override
    public Mono<Order> updateStatus(String orderId, OrderStatus target, String note, Shipment shipment) {
        return getById(orderId).flatMap(order -> transition(order, target, note, shipment));
    }

    @Override
    public Flux<PackingResult> packOrders(List<String> orderIds, String note) {
        // Jusqu'à quatre écritures simultanées, réponses dans l'ordre de la sélection.
        // Seuls les refus métier sont convertis en résultats individuels.
        return Flux.fromIterable(orderIds).flatMapSequential(id ->
                updateStatus(id, OrderStatus.PACKED, note, null)
                        .map(saved -> new PackingResult(id, PackingResult.Outcome.PACKED))
                        .onErrorReturn(OrderNotFoundException.class, new PackingResult(id, PackingResult.Outcome.NOT_FOUND))
                        .onErrorReturn(OrderConflictException.class, new PackingResult(id, PackingResult.Outcome.CONFLICT)), 4);
    }

    private Mono<Order> transition(Order order, OrderStatus target, String note, Shipment shipment) {
        Order changed = order.transitionTo(target, clock.instant(), note, shipment);
        return writer.update(changed, order.status());
    }

    @Override
    public Flux<Order> listOrders(OrderSearchQuery query) {
        return search.findAll(query);
    }

    @Override
    public Mono<Map<OrderStatus, Long>> countByStatus() {
        return search.countByStatus().map(counts -> {
            var result = new EnumMap<OrderStatus, Long>(OrderStatus.class);
            for (OrderStatus status : OrderStatus.values()) {
                result.put(status, counts.getOrDefault(status, 0L));
            }
            return result;
        });
    }

    public Mono<Long> autoCompleteDeliveredForStaleShippedOrders() {
        // Spring réutilise le Publisher planifié. Il faut recalculer la borne à chaque passage.
        return Flux.defer(() -> staleOrders.findShippedBefore(clock.instant().minus(7, ChronoUnit.DAYS)))
                .flatMap(order -> transition(order, OrderStatus.DELIVERED, "Auto-complete by batch job", null)
                        // Un autre réplica a déjà traité cette commande. Continuer avec les autres.
                        .onErrorResume(OrderConflictException.class, ignored -> Mono.empty()), 4)
                .count();
    }
}
