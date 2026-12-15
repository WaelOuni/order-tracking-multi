package com.example.ordertracking.bdd;

import com.example.ordertracking.bdd.InMemoryOrderTrackingTestConfig.InMemoryOrderStore;
import com.example.ordertracking.domain.model.OrderStatus;
import io.cucumber.java.Before;
import io.cucumber.java.fr.Alors;
import io.cucumber.java.fr.Quand;
import io.cucumber.java.fr.Soit;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.Arrays;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

public class OrderTrackingStepDefinitions {
    private final WebTestClient anonymous;
    private final WebTestClient client;
    private final InMemoryOrderStore store;
    private WebTestClient.BodyContentSpec response;

    public OrderTrackingStepDefinitions(WebTestClient anonymous, InMemoryOrderStore store) {
        this.anonymous = anonymous;
        this.client = anonymous.mutate()
                .defaultHeaders(headers -> headers.setBasicAuth("scenario", "scenario-test"))
                .build();
        this.store = store;
    }

    @Before
    public void resetState() {
        store.clear();
    }

    @Soit("la commande {string} du client {string}")
    public void givenOrder(String orderId, String customerId) {
        // Une précondition doit échouer à l'étape qui l'a créée.
        register(orderId, customerId);
        assertStatus(201);
    }

    @Quand("je crée la commande {string} pour le client {string}")
    public void register(String orderId, String customerId) {
        response = client.post().uri("/api/orders")
                .bodyValue(Map.of("orderId", orderId, "customerId", customerId))
                .exchange().expectBody();
    }

    @Quand("je consulte la commande {string}")
    public void track(String orderId) {
        response = client.get().uri("/api/orders/{id}", orderId).exchange().expectBody();
    }

    @Quand("je consulte la commande {string} sans identifiants")
    public void trackAnonymously(String orderId) {
        response = anonymous.get().uri("/api/orders/{id}", orderId).exchange().expectBody();
    }

    @Quand("je passe {string} au statut {string} avec la note {string}")
    public void update(String orderId, String status, String note) {
        response = client.put().uri("/api/orders/{id}/status", orderId)
                .bodyValue(Map.of("status", status, "note", note))
                .exchange().expectBody();
    }

    @Quand("je filtre les commandes par statut {string}")
    public void listByStatus(String status) {
        response = client.get().uri("/api/orders?status={status}", status).exchange().expectBody();
    }

    @Alors("le code HTTP est {int}")
    public void assertStatus(int expected) {
        assertThat(response.returnResult().getStatus().value()).isEqualTo(expected);
    }

    @Alors("la commande {string} du client {string} est au statut {string}")
    public void assertOrder(String id, String customerId, String status) {
        response.jsonPath("$.id").isEqualTo(id)
                .jsonPath("$.customerId").isEqualTo(customerId)
                .jsonPath("$.status").isEqualTo(status)
                .jsonPath("$.createdAt").isNotEmpty()
                .jsonPath("$.updatedAt").isNotEmpty();
    }

    @Alors("le dernier événement indique {string} avec la note {string}")
    public void assertLastEvent(String status, String note) {
        response.jsonPath("$.history[-1].status").isEqualTo(status)
                .jsonPath("$.history[-1].note").isEqualTo(note);
    }

    @Alors("la liste contient seulement la commande {string} du client {string} au statut {string}")
    public void assertSingleOrder(String id, String customerId, String status) {
        response.jsonPath("$.length()").isEqualTo(1)
                .jsonPath("$[0].id").isEqualTo(id)
                .jsonPath("$[0].customerId").isEqualTo(customerId)
                .jsonPath("$[0].status").isEqualTo(status);
    }

    @Alors("le problème {string} indique {string}")
    public void assertProblem(String title, String detail) {
        response.jsonPath("$.title").isEqualTo(title)
                .jsonPath("$.detail").isEqualTo(detail);
    }

    @Alors("les événements en attente pour {string} sont {string}")
    public void assertPending(String id, String statuses) {
        var expected = Arrays.stream(statuses.split(",")).map(OrderStatus::valueOf).toList();
        assertThat(store.pendingStatuses(id)).containsExactlyElementsOf(expected);
    }
}
