package com.example.ordertracking.application;

import com.example.ordertracking.application.port.out.LoadOrderPort;
import com.example.ordertracking.application.port.out.LoadStaleOrdersPort;
import com.example.ordertracking.application.port.out.OrderSearchQuery;
import com.example.ordertracking.application.port.out.SaveOrderPort;
import com.example.ordertracking.application.port.out.SearchOrdersPort;
import com.example.ordertracking.application.service.OrderTrackingService;
import com.example.ordertracking.domain.model.Order;
import com.example.ordertracking.domain.model.OrderConflictException;
import com.example.ordertracking.domain.model.OrderNotFoundException;
import com.example.ordertracking.domain.model.OrderStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import reactor.test.publisher.TestPublisher;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.mockito.Mockito.*;

class OrderTrackingServiceTest {
    private static final Instant NOW = Instant.parse("2026-01-30T12:00:00Z");
    private static final Order NEW_ORDER = Order.create("o-1", "c-1", NOW);
    private final LoadOrderPort reader = mock();
    private final SaveOrderPort writer = mock();
    private final LoadStaleOrdersPort stale = mock();
    private final SearchOrdersPort search = mock();
    private OrderTrackingService service;

    @BeforeEach
    void setUp() {
        service = new OrderTrackingService(reader, writer, stale, search, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void insertsOnlyOnSubscriptionWithoutAReadBeforeWrite() {
        when(writer.insert(NEW_ORDER)).thenReturn(Mono.just(NEW_ORDER));
        Mono<Order> registration = service.register("o-1", "c-1");
        verifyNoInteractions(reader, writer);
        StepVerifier.create(registration).expectNext(NEW_ORDER).verifyComplete();
        verify(writer).insert(NEW_ORDER);
        verifyNoInteractions(reader);
    }

    @Test
    void propagatesDuplicateKeyConflictsWithoutRetryingTheCommand() {
        when(writer.insert(NEW_ORDER)).thenReturn(Mono.error(new OrderConflictException("Order already exists: o-1")));
        StepVerifier.create(service.register("o-1", "c-1")).expectErrorMessage("Order already exists: o-1").verify();
        verify(writer).insert(NEW_ORDER);
    }

    @Test
    void anEmptyLookupDoesNotWriteAnything() {
        when(reader.findById("unknown")).thenReturn(Mono.empty());
        StepVerifier.create(service.updateStatus("unknown", OrderStatus.PACKED, "Packed", null))
                .expectError(OrderNotFoundException.class).verify();
        verifyNoInteractions(writer);
    }

    @Test
    void savesWithTheStatusReadBeforeTheTransition() {
        Order packed = NEW_ORDER.transitionTo(OrderStatus.PACKED, NOW, "Packed");
        when(reader.findById("o-1")).thenReturn(Mono.just(NEW_ORDER));
        when(writer.update(packed, OrderStatus.CREATED)).thenReturn(Mono.just(packed));
        StepVerifier.create(service.updateStatus("o-1", OrderStatus.PACKED, "Packed", null))
                .expectNext(packed).verifyComplete();
    }

    @Test
    void pageHonoursDemandAndCancellation() {
        var filters = new OrderSearchQuery(null, null, null, null, null, 0, 5, null, null);
        TestPublisher<Order> source = TestPublisher.create();
        when(search.findAll(filters)).thenReturn(source.flux());
        // Partir d'une demande nulle permet de repérer une collecte implicite de toute la page.
        StepVerifier.create(service.listOrders(filters), 0)
                .then(() -> source.assertMaxRequested(0))
                .thenRequest(1)
                .then(() -> source.assertMaxRequested(1).next(NEW_ORDER))
                .expectNext(NEW_ORDER)
                .thenCancel().verify(Duration.ofSeconds(2));
        source.assertCancelled();
    }

    @Test
    void batchCountsOnlySuccessfulWritesAndRecomputesTheLookupAtEveryRun() {
        Instant limit = NOW.minus(Duration.ofDays(7));
        Order a = shipment("a", limit.minusSeconds(1));
        Order b = shipment("b", limit.minusSeconds(1));
        when(stale.findShippedBefore(limit)).thenReturn(Flux.just(a, b)).thenReturn(Flux.empty());
        when(writer.update(argThat(o -> o != null && o.id().equals("a")), eq(OrderStatus.SHIPPED)))
                .thenReturn(Mono.error(new OrderConflictException("concurrent job")));
        var delivered = b.transitionTo(OrderStatus.DELIVERED, NOW, "Auto-complete by batch job");
        when(writer.update(delivered, OrderStatus.SHIPPED)).thenReturn(Mono.just(delivered));

        Mono<Long> scheduled = service.autoCompleteDeliveredForStaleShippedOrders();
        StepVerifier.create(Flux.concat(scheduled, scheduled)).expectNext(1L, 0L).verifyComplete();
    }

    private static Order shipment(String id, Instant at) {
        return Order.create(id, "c-1", at).transitionTo(OrderStatus.PACKED, at, "Packed")
                .transitionTo(OrderStatus.SHIPPED, at, "Shipped");
    }
}
