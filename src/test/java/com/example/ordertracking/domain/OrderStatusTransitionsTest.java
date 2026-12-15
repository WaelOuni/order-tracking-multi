package com.example.ordertracking.domain;

import com.example.ordertracking.domain.model.Order;
import com.example.ordertracking.domain.model.OrderConflictException;
import com.example.ordertracking.domain.model.OrderStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Instant;

import static com.example.ordertracking.domain.model.OrderStatus.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderStatusTransitionsTest {
    private static final Instant NOW = Instant.parse("2026-02-01T10:00:00Z");
    private static final Order CREATED_ORDER = Order.create("o-1", "c-1", NOW);

    @ParameterizedTest
    @EnumSource(OrderStatus.class)
    void onlyTheSpecifiedTransitionsExist(OrderStatus target) {
        // Les huit cibles multipliées par les huit sources couvrent aussi les auto-transitions.
        assertThat(CREATED.canTransitionTo(target)).isEqualTo(target == PACKED || target == CANCELLED);
        assertThat(PACKED.canTransitionTo(target)).isEqualTo(target == SHIPPED || target == CANCELLED);
        assertThat(SHIPPED.canTransitionTo(target)).isEqualTo(target == DELIVERED);
        assertThat(CANCELLED.canTransitionTo(target)).isFalse();
        assertThat(DELIVERED.canTransitionTo(target)).isEqualTo(target == RETURN_REQUESTED);
        assertThat(RETURN_REQUESTED.canTransitionTo(target)).isEqualTo(target == RETURNED || target == RETURN_DECLINED);
        assertThat(RETURNED.canTransitionTo(target)).isFalse();
        assertThat(RETURN_DECLINED.canTransitionTo(target)).isFalse();
    }

    @Test
    void leavesPreviousVersionsIntact() {
        Order packed = CREATED_ORDER.transitionTo(PACKED, NOW.plusSeconds(5), "Packed");
        Order shipped = packed.transitionTo(SHIPPED, NOW.plusSeconds(10), "Shipped");
        assertThat(CREATED_ORDER.status()).isEqualTo(CREATED);
        assertThat(packed.history()).hasSize(2);
        assertThat(shipped.history()).extracting("status").containsExactly("CREATED", "PACKED", "SHIPPED");
        assertThat(shipped.history().getLast().occurredAt()).isEqualTo(shipped.updatedAt());
        assertThatThrownBy(() -> shipped.history().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rejectsASkippedStep() {
        assertThatThrownBy(() -> CREATED_ORDER.transitionTo(DELIVERED, NOW, "Early"))
                .isInstanceOf(OrderConflictException.class)
                .hasMessage("Invalid transition from CREATED to DELIVERED");
    }
}
