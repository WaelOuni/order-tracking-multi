package com.example.ordertracking.adapter.in.rest;

import com.example.ordertracking.adapter.in.rest.dto.OrderResponse;
import com.example.ordertracking.application.port.in.ListOrdersUseCase;
import com.example.ordertracking.application.port.in.RegisterOrderUseCase;
import com.example.ordertracking.application.port.in.TrackOrderUseCase;
import com.example.ordertracking.application.port.in.UpdateOrderStatusUseCase;
import com.example.ordertracking.application.port.out.OrderSearchQuery;
import com.example.ordertracking.config.SecurityConfig;
import com.example.ordertracking.domain.model.Order;
import com.example.ordertracking.domain.model.OrderConflictException;
import com.example.ordertracking.domain.model.OrderNotFoundException;
import com.example.ordertracking.domain.model.OrderStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import reactor.test.publisher.PublisherProbe;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@WebFluxTest(controllers = OrderTrackingController.class, properties = {
        "app.security.user.name=reader",
        "app.security.user.password=reader-test",
        "app.cors.allowed-origins=http://localhost:5173,http://127.0.0.1:5173"
})
@Import({OrderRestMapper.class, SecurityConfig.class})
class OrderTrackingControllerTest {

    private static final Instant NOW = Instant.parse("2026-02-01T10:00:00Z");
    private static final Order ORDER = Order.create("o-1", "c-1", NOW);

    @Autowired private WebTestClient anonymous;
    @MockitoBean private RegisterOrderUseCase register;
    @MockitoBean private TrackOrderUseCase track;
    @MockitoBean private UpdateOrderStatusUseCase update;
    @MockitoBean private ListOrdersUseCase list;

    private WebTestClient client;

    @BeforeEach
    void authenticate() {
        // Ces tests traversent le filtre HTTP Basic, y compris les refus d'accès.
        client = anonymous.mutate()
                .defaultHeaders(headers -> headers.setBasicAuth("reader", "reader-test"))
                .build();
    }

    @Test
    void returnsCreatedOrderAndItsInitialEvent() {
        when(register.register("o-1", "c-1")).thenReturn(Mono.just(ORDER));

        client.post().uri("/api/orders").bodyValue(Map.of("orderId", "o-1", "customerId", "c-1"))
                .exchange().expectStatus().isCreated()
                .expectBody()
                .jsonPath("$.id").isEqualTo("o-1")
                .jsonPath("$.createdAt").isEqualTo(NOW.toString())
                .jsonPath("$.updatedAt").isEqualTo(NOW.toString())
                .jsonPath("$.history[0].status").isEqualTo("CREATED");
    }

    @Test
    void returnsUpdatedOrderWithTheNewNote() {
        Order packed = ORDER.transitionTo(OrderStatus.PACKED, NOW.plusSeconds(60), "Packed");
        when(update.updateStatus("o-1", OrderStatus.PACKED, "Packed", null)).thenReturn(Mono.just(packed));

        client.put().uri("/api/orders/o-1/status").bodyValue(Map.of("status", "PACKED", "note", "Packed"))
                .exchange().expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("PACKED")
                .jsonPath("$.history[1].note").isEqualTo("Packed");
    }

    @Test
    void returnsProblemDetailForAnUnknownOrder() {
        when(track.getById("missing")).thenReturn(Mono.error(new OrderNotFoundException("missing")));

        client.get().uri("/api/orders/missing").exchange().expectStatus().isNotFound()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody().jsonPath("$.title").isEqualTo("Resource not found");
    }

    @Test
    void distinguishesABusinessConflictFromABadRequest() {
        when(update.updateStatus("o-1", OrderStatus.DELIVERED, "Skipped", null))
                .thenReturn(Mono.error(new OrderConflictException("Invalid transition from CREATED to DELIVERED")));

        client.put().uri("/api/orders/o-1/status").bodyValue(Map.of("status", "DELIVERED", "note", "Skipped"))
                .exchange().expectStatus().isEqualTo(409)
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody().jsonPath("$.title").isEqualTo("Business rule violation")
                .jsonPath("$.detail").isEqualTo("Invalid transition from CREATED to DELIVERED");
    }

    static Stream<Arguments> invalidBatches() {
        return Stream.of(Arguments.of(List.of()), Arguments.of(List.of("a", "a")),
                Arguments.of(List.of("a", "  ")), Arguments.of(List.of("a", "b/c")),
                Arguments.of(IntStream.rangeClosed(1, 26).mapToObj(Integer::toString).toList()));
    }

    @ParameterizedTest
    @MethodSource("invalidBatches")
    void validatesTheEntireBatchBeforePacking(List<String> ids) {
        client.post().uri("/api/orders/batch/pack").bodyValue(Map.of("orderIds", ids, "note", "Ready"))
                .exchange().expectStatus().isBadRequest();
        verifyNoInteractions(update);
    }

    @Test
    void rejectsIncompleteShipmentDetails() {
        client.put().uri("/api/orders/o-1/status")
                .bodyValue(Map.of("status", "SHIPPED", "note", "Sent", "shipment", Map.of("carrier", "Post")))
                .exchange().expectStatus().isBadRequest().expectBody().jsonPath("$.title").isEqualTo("Invalid shipment");
        verifyNoInteractions(update);
    }

    @Test
    void requiresAuthenticationForQueuesAndPacking() {
        anonymous.get().uri("/api/orders/stats/by-status").exchange().expectStatus().isUnauthorized();
        anonymous.post().uri("/api/orders/batch/pack").bodyValue(Map.of("orderIds", List.of("a"), "note", "Ready"))
                .exchange().expectStatus().isUnauthorized();
        verifyNoInteractions(update, list);
    }

    static Stream<Arguments> invalidIds() {
        return Stream.of(Arguments.of(" ", "c"), Arguments.of("o", ""),
                Arguments.of(".", "c"), Arguments.of("..", "c"), Arguments.of("a\tb", "c"),
                Arguments.of("a/b", "c"), Arguments.of("a\\b", "c"), Arguments.of("a?b", "c"),
                Arguments.of("a#b", "c"), Arguments.of("x".repeat(129), "c"), Arguments.of("o", "x".repeat(129)));
    }

    @ParameterizedTest
    @MethodSource("invalidIds")
    void rejectsInvalidIdentifiersBeforeCallingTheService(String id, String customer) {
        client.post().uri("/api/orders").bodyValue(Map.of("orderId", id, "customerId", customer))
                .exchange().expectStatus().isBadRequest();
        verifyNoInteractions(register);
    }

    @Test
    void rejectsAnUnknownEnumValue() {
        client.put().uri("/api/orders/o-1/status").bodyValue(Map.of("status", "UPDATED", "note", "Unknown"))
                .exchange().expectStatus().isBadRequest()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody().jsonPath("$.detail")
                .value(String.class, detail -> assertThat(detail).contains("status", "CREATED", "CANCELLED"));
        verifyNoInteractions(update);
    }

    @Test
    void rejectsBlankAndOversizedNotes() {
        for (String note : new String[]{"  ", "x".repeat(1001)}) {
            client.put().uri("/api/orders/o-1/status").bodyValue(Map.of("status", "PACKED", "note", note))
                    .exchange().expectStatus().isBadRequest();
        }
        verifyNoInteractions(update);
    }

    @Test
    void refusesNonJsonWritesEvenWhenAuthenticated() {
        client.post().uri("/api/orders").contentType(MediaType.TEXT_PLAIN)
                .bodyValue("orderId=o-1&customerId=c-1").exchange().expectStatus().isEqualTo(415);
        client.put().uri("/api/orders/o-1/status").contentType(MediaType.TEXT_PLAIN)
                .bodyValue("status=PACKED&note=Ready").exchange().expectStatus().isEqualTo(415);
        verifyNoInteractions(register, update);
    }

    @ParameterizedTest
    @ValueSource(strings = {"status=UPDATED", "updatedFrom=yesterday", "updatedTo=noon",
            "updatedFrom=2026-02-02T00:00:00Z&updatedTo=2026-02-01T00:00:00Z",
            "page=abc", "sortBy=customerId", "sortDir=backwards"})
    void rejectsInvalidSearchParameters(String filter) {
        client.get().uri("/api/orders?" + filter).exchange().expectStatus().isBadRequest();
        verifyNoInteractions(list);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "?page=-1&size=0"})
    void returnsAJsonArrayByDefaultWithBoundedPagination(String query) {
        when(list.listOrders(any())).thenReturn(Flux.just(ORDER));

        client.get().uri("/api/orders" + query).exchange().expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                .expectBody().jsonPath("$[0].id").isEqualTo("o-1");

        verify(list).listOrders(new OrderSearchQuery(null, null, null, null, null, 0, 50, "updatedAt", "desc"));
    }

    @Test
    void combinesAllFiltersAndCapsThePageSize() {
        when(list.listOrders(any())).thenReturn(Flux.empty());

        client.get().uri("/api/orders?orderId=o&customerId=c&status=shipped&page=1&size=1000"
                        + "&updatedFrom=2026-02-01T00:00:00Z&updatedTo=2026-02-10T23:59:59Z&sortBy=createdAt&sortDir=asc")
                .exchange().expectStatus().isOk().expectBody().json("[]");

        verify(list).listOrders(new OrderSearchQuery("o", "c", "SHIPPED", Instant.parse("2026-02-01T00:00:00Z"),
                Instant.parse("2026-02-10T23:59:59Z"), 1, 500, "createdAt", "asc"));
    }

    @Test
    void streamsNdjsonBeforeCompletionAndPropagatesCancellation() {
        // La source ne se termine jamais. Un collectList() empêcherait donc la
        // livraison de la première commande et ferait échouer le test.
        var source = PublisherProbe.of(Flux.just(ORDER).concatWith(Flux.never()));
        when(list.listOrders(any())).thenReturn(source.flux());

        Flux<OrderResponse> orders = client.get().uri("/api/orders").accept(MediaType.APPLICATION_NDJSON)
                .exchange().expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_NDJSON)
                .returnResult(OrderResponse.class).getResponseBody();

        StepVerifier.create(orders)
                .assertNext(order -> assertThat(order.id()).isEqualTo("o-1"))
                .thenCancel().verify(Duration.ofSeconds(3));
        source.assertWasCancelled();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/orders", "/api/orders/o-1", "/actuator/prometheus", "/actuator/metrics"})
    void protectsOrdersAndOperationalMetrics(String path) {
        anonymous.get().uri(path).exchange().expectStatus().isUnauthorized();
        verifyNoInteractions(track, list);
    }

    @Test
    void refusesWritesWithMissingOrIncorrectCredentials() {
        anonymous.post().uri("/api/orders").bodyValue(Map.of("orderId", "o-1", "customerId", "c-1"))
                .exchange().expectStatus().isUnauthorized();
        anonymous.put().uri("/api/orders/o-1/status").headers(headers -> headers.setBasicAuth("reader", "wrong"))
                .bodyValue(Map.of("status", "PACKED", "note", "Ready"))
                .exchange().expectStatus().isUnauthorized();
        verifyNoInteractions(register, update);
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://localhost:5173", "http://127.0.0.1:5173"})
    void allowsPreflightForTheConfiguredFrontend(String origin) {
        preflight(origin).expectStatus().is2xxSuccessful()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, origin);
        verifyNoInteractions(update);
    }

    @Test
    void rejectsAnUntrustedOrigin() {
        preflight("https://example.invalid").expectStatus().isForbidden()
                .expectHeader().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN);
        verifyNoInteractions(update);
    }

    private WebTestClient.ResponseSpec preflight(String origin) {
        // Le contrôle CORS compare schéma, hôte et port. Une URI relative
        // ne représente pas l'origine réelle de la cible dans ce test en mémoire.
        return anonymous.options().uri("http://localhost:8080/api/orders/o-1/status")
                .header(HttpHeaders.ORIGIN, origin)
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "PUT")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization,content-type")
                .exchange();
    }
}
