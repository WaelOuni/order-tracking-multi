package com.example.ordertracking.integration;

import com.example.ordertracking.adapter.out.kafka.KafkaOrderEventPublisher;
import com.example.ordertracking.application.port.out.OrderEvent;
import com.example.ordertracking.application.port.out.PublishOrderEventPort;
import com.example.ordertracking.application.service.OrderTrackingService;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.data.mongodb.core.ReactiveMongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.mongodb.MongoDBContainer;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Test de bout en bout côté serveur. Un port HTTP aléatoire et deux conteneurs
 * éphémères permettent de lancer la suite sans toucher aux services de développement.
 */
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.security.user.name=integration",
        "app.security.user.password=integration-only",
        "app.jobs.stale-order-completion-cron=-",
        "spring.kafka.properties.security.protocol=PLAINTEXT",
        "app.outbox.delay=200ms",
        "app.outbox.lease=PT2S"
})
@DirtiesContext
class OrderTrackingIT {

    private static final Instant NOW = Instant.parse("2026-03-10T10:00:00Z");
    private static final String RETRY_ID = "retry-1";

    @Container
    static final MongoDBContainer MONGO = new MongoDBContainer("mongo:8.0.40");

    @Container
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.3.2");

    @DynamicPropertySource
    static void containers(DynamicPropertyRegistry properties) {
        properties.add("spring.mongodb.uri", () -> MONGO.getConnectionString() + "/tracking_it");
        properties.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestWiring {
        @Bean
        @Primary
        Clock fixedClock() {
            // Les commandes ont exactement la même date. Le tri secondaire devient indispensable.
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }

        @Bean
        @Primary
        FailOncePublisher failOncePublisher(KafkaOrderEventPublisher kafka) {
            return new FailOncePublisher(kafka);
        }
    }

    // Une seule panne contrôlée en sortie. Le relais, MongoDB et les envois suivants sont réels.
    static class FailOncePublisher implements PublishOrderEventPort {
        private final KafkaOrderEventPublisher kafka;
        private final AtomicReference<OrderEvent> rejected = new AtomicReference<>();

        FailOncePublisher(KafkaOrderEventPublisher kafka) {
            this.kafka = kafka;
        }

        @Override
        public Mono<Void> publishStatusChanged(OrderEvent event) {
            return Mono.defer(() -> {
                if (RETRY_ID.equals(event.orderId()) && rejected.compareAndSet(null, event)) {
                    return Mono.error(new IllegalStateException("Simulated transport failure"));
                }
                return kafka.publishStatusChanged(event);
            });
        }
    }

    @Autowired
    private FailOncePublisher publisher;

    private WebTestClient anonymous;
    private WebTestClient http;

    @BeforeEach
    void connect(@LocalServerPort int port) {
        anonymous = WebTestClient.bindToServer().baseUrl("http://localhost:" + port)
                .responseTimeout(Duration.ofSeconds(15)).build();
        http = anonymous.mutate()
                .defaultHeaders(headers -> headers.setBasicAuth("integration", "integration-only")).build();
    }

    @Test
    void exposesProbeStatusAndOpenApiWithoutCredentials() {
        for (String probe : List.of("liveness", "readiness")) {
            anonymous.get().uri("/actuator/health/{probe}", probe).exchange().expectStatus().isOk()
                    .expectBody().jsonPath("$.status").isEqualTo("UP")
                    .jsonPath("$.components").doesNotExist();
        }
        anonymous.get().uri("/v3/api-docs").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.paths['/api/orders'].post").exists();
    }

    @Test
    void combinesLiteralFiltersAndPaginatesTiedDatesInBothDirections() {
        // Les témoins font échouer le test si un filtre disparaît ou si le point devient une regex.
        register("page-2", "Client.A").expectStatus().isCreated();
        register("page-1", "Client.A").expectStatus().isCreated();
        register("page-3", "ClientXA").expectStatus().isCreated();
        register("other-4", "Client.A").expectStatus().isCreated();
        register("page-5", "Client.A").expectStatus().isCreated();
        transition("page-5", "PACKED").expectStatus().isOk();

        String filters = "/api/orders?orderId=PAGE-&customerId=client.a&status=CREATED";
        String pages = filters + "&updatedFrom=" + NOW + "&updatedTo=" + NOW
                + "&sortBy=createdAt&sortDir=asc&size=1";
        http.get().uri(pages + "&page=0").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.length()").isEqualTo(1).jsonPath("$[0].id").isEqualTo("page-1");
        http.get().uri(pages + "&page=1").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.length()").isEqualTo(1).jsonPath("$[0].id").isEqualTo("page-2");
        http.get().uri(filters + "&sortBy=updatedAt&sortDir=desc").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.length()").isEqualTo(2)
                .jsonPath("$[0].id").isEqualTo("page-2").jsonPath("$[1].id").isEqualTo("page-1");
        http.get().uri(filters + "&updatedFrom=" + NOW.plusMillis(1)).exchange().expectStatus().isOk()
                .expectBody().json("[]");
        http.get().uri(filters + "&updatedTo=" + NOW.minusMillis(1)).exchange().expectStatus().isOk()
                .expectBody().json("[]");
    }

    @Test
    void packsOnlyEligibleOrdersThenPersistsShipmentAndReturn() {
        register("wf-1", "c-wf").expectStatus().isCreated();
        register("wf-2", "c-wf").expectStatus().isCreated();
        transition("wf-2", "CANCELLED").expectStatus().isOk();
        http.post().uri("/api/orders/batch/pack")
                .bodyValue(Map.of("orderIds", List.of("wf-1", "absent", "wf-2"), "note", "Batch #42"))
                .exchange().expectStatus().isOk().expectBody()
                .jsonPath("$[0].orderId").isEqualTo("wf-1").jsonPath("$[0].outcome").isEqualTo("PACKED")
                .jsonPath("$[1].outcome").isEqualTo("NOT_FOUND")
                .jsonPath("$[2].outcome").isEqualTo("CONFLICT");

        var shipment = Map.of("carrier", "Post", "trackingNumber", "00123");
        http.put().uri("/api/orders/wf-1/status")
                .bodyValue(Map.of("status", "CANCELLED", "shipment", shipment, "note", "Incorrect"))
                .exchange().expectStatus().isBadRequest();
        http.put().uri("/api/orders/wf-1/status")
                .bodyValue(Map.of("status", "SHIPPED", "shipment", shipment, "note", "Sent"))
                .exchange().expectStatus().isOk();
        transition("wf-1", "DELIVERED").expectStatus().isOk();
        transition("wf-1", "RETURN_REQUESTED").expectStatus().isOk();
        http.get().uri("/api/orders/stats/by-status").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.RETURN_REQUESTED").isEqualTo(1)
                .jsonPath("$.RETURN_DECLINED").isEqualTo(0);
        transition("wf-1", "RETURNED").expectStatus().isOk();
        http.get().uri("/api/orders/wf-1").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.history[1].note").isEqualTo("Batch #42")
                .jsonPath("$.history[2].shipment.carrier").isEqualTo("Post")
                .jsonPath("$.history[2].shipment.trackingNumber").isEqualTo("00123")
                .jsonPath("$.history[5].status").isEqualTo("RETURNED");
        http.get().uri("/api/orders/stats/by-status").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.RETURN_REQUESTED").isEqualTo(0).jsonPath("$.RETURNED").isEqualTo(1);
        assertThat(consumeEvents("wf-1", 6)).extracting(event -> event.path("status").asString())
                .containsExactly("CREATED", "PACKED", "SHIPPED", "DELIVERED", "RETURN_REQUESTED", "RETURNED");
    }

    @Test
    void streamsOrdersAsNdjson() {
        register("stream-1", "c-3").expectStatus().isCreated();
        register("stream-2", "c-3").expectStatus().isCreated();
        var stream = http.get().uri("/api/orders?orderId=stream-&sortDir=asc")
                .accept(MediaType.APPLICATION_NDJSON).exchange().expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_NDJSON)
                .returnResult(JsonNode.class).getResponseBody();
        StepVerifier.create(stream, 1)
                .expectNextMatches(order -> order.path("id").asString().equals("stream-1"))
                .thenRequest(1)
                .expectNextMatches(order -> order.path("id").asString().equals("stream-2"))
                .expectComplete().verify(Duration.ofSeconds(5));
    }

    @Test
    void admitsASingleWriterWhenRequestsCompete() throws Exception {
        assertThat(race(() -> register("race-1", "c-1"))).containsExactlyInAnyOrder(201, 409);
        assertThat(race(() -> transition("race-1", "PACKED"))).containsExactlyInAnyOrder(200, 409);
        http.get().uri("/api/orders/race-1").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.status").isEqualTo("PACKED")
                .jsonPath("$.history.length()").isEqualTo(2);
    }

    @Test
    void concurrentJobsOnlyCompleteOrdersOlderThanSevenDays(
            @Autowired ReactiveMongoTemplate mongo, @Autowired OrderTrackingService service) {
        var cutoff = NOW.minus(Duration.ofDays(7));
        var setup = mongo.insert(legacyShipment("old", cutoff.minusMillis(1)), "orders")
                .then(mongo.insert(legacyShipment("boundary", cutoff), "orders"));
        var run = service.autoCompleteDeliveredForStaleShippedOrders();
        StepVerifier.create(setup.then(Mono.zip(run, run, Long::sum)))
                .expectNext(1L).expectComplete().verify(Duration.ofSeconds(10));

        http.get().uri("/api/orders/old").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.status").isEqualTo("DELIVERED")
                .jsonPath("$.history.length()").isEqualTo(4);
        http.get().uri("/api/orders/boundary").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.status").isEqualTo("SHIPPED");
    }

    private Document legacyShipment(String id, Instant shippedAt) {
        // Une commande écrite avant la migration ne possède ni outbox ni bail.
        var date = Date.from(shippedAt);
        var history = List.of("CREATED", "PACKED", "SHIPPED").stream()
                .map(status -> new Document("orderId", id).append("status", status)
                        .append("occurredAt", date).append("note", status))
                .toList();
        return new Document("_id", id).append("customerId", "c-4").append("status", "SHIPPED")
                .append("createdAt", date).append("updatedAt", date).append("history", history);
    }

    private List<Integer> race(Supplier<WebTestClient.ResponseSpec> request) throws Exception {
        // Les deux clients partent ensemble. Aucune hypothèse sur le client qui gagnera.
        var start = new CyclicBarrier(2);
        Callable<Integer> send = () -> {
            start.await(5, TimeUnit.SECONDS);
            return request.get().expectBody().returnResult().getStatus().value();
        };
        try (var clients = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = clients.submit(send);
            var second = clients.submit(send);
            return List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS));
        }
    }

    @Test
    void retriesTheOriginalEventAndKeepsPerOrderKafkaSequence() {
        register(RETRY_ID, "c-2").expectStatus().isCreated();
        transition(RETRY_ID, "PACKED").expectStatus().isOk();
        transition(RETRY_ID, "SHIPPED").expectStatus().isOk();

        List<JsonNode> events = consumeEvents(RETRY_ID, 3);
        assertThat(events).extracting(event -> event.path("status").asString())
                .containsExactly("CREATED", "PACKED", "SHIPPED");
        assertThat(events).extracting(event -> event.path("sequence").asInt())
                .containsExactly(1, 2, 3);
        assertThat(publisher.rejected.get()).isNotNull();
        assertThat(events.getFirst().path("eventId").asString()).isEqualTo(publisher.rejected.get().eventId());
        assertThat(events).allSatisfy(event -> {
            assertThat(event.path("customerId").asString()).isEqualTo("c-2");
            assertThat(Instant.parse(event.path("updatedAt").asString())).isEqualTo(NOW);
        });
    }

    private List<JsonNode> consumeEvents(String orderId, int count) {
        Map<String, Object> config = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "tracking-it-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false
        );
        try (var consumer = new KafkaConsumer<>(config, new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of("order.status.changed"));
            var mapper = JsonMapper.builder().build();
            // Livraison au moins une fois. Le consommateur déduplique et conserve l'ordre d'arrivée.
            var events = new LinkedHashMap<String, JsonNode>();
            long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
            while (events.size() < count && System.nanoTime() < deadline) {
                for (var record : consumer.poll(Duration.ofMillis(500))) {
                    var event = mapper.readTree(record.value());
                    if (orderId.equals(event.path("orderId").asString())) {
                        assertThat(record.key()).isEqualTo(orderId);
                        events.putIfAbsent(event.path("eventId").asString(), event);
                    }
                }
            }
            return List.copyOf(events.values());
        }
    }

    private WebTestClient.ResponseSpec register(String orderId, String customerId) {
        return http.post().uri("/api/orders").contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("orderId", orderId, "customerId", customerId)).exchange();
    }

    private WebTestClient.ResponseSpec transition(String orderId, String status) {
        return http.put().uri("/api/orders/{id}/status", orderId).contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("status", status, "note", "IT " + status)).exchange();
    }
}
