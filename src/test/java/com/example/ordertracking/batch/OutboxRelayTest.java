package com.example.ordertracking.batch;

import com.example.ordertracking.application.port.out.OrderEvent;
import com.example.ordertracking.application.port.out.OutboxPort;
import com.example.ordertracking.application.port.out.PublishOrderEventPort;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class OutboxRelayTest {
    private final OutboxPort outbox = mock();
    private final PublishOrderEventPort publisher = mock();
    private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();
    private final OutboxRelay relay = new OutboxRelay(outbox, publisher, metrics);
    private final OrderEvent event = new OrderEvent("o-1", "c-1", "CREATED", Instant.EPOCH, "event-1", 1);

    @Test
    void neverRemovesAnEventBeforeKafkaAcknowledgesIt() {
        Sinks.Empty<Void> broker = Sinks.empty();
        when(outbox.claimNext()).thenReturn(Mono.just(event)).thenReturn(Mono.empty());
        when(publisher.publishStatusChanged(event)).thenReturn(broker.asMono());
        when(outbox.acknowledge(event)).thenReturn(Mono.empty());

        StepVerifier.create(relay.dispatch())
                .then(() -> verify(outbox, never()).acknowledge(any()))
                .then(() -> broker.tryEmitEmpty())
                .expectComplete().verify(Duration.ofSeconds(2));
        verify(outbox).acknowledge(event);
        verify(outbox, times(2)).claimNext();
        assertThat(metrics.counter("order.outbox.deliveries", "result", "success").count()).isOne();
    }

    @Test
    void keepsFailedEventsForALaterPassAndMovesOn() {
        when(outbox.claimNext()).thenReturn(Mono.just(event)).thenReturn(Mono.empty());
        when(publisher.publishStatusChanged(event)).thenReturn(Mono.error(new IllegalStateException("offline")));
        StepVerifier.create(relay.dispatch()).verifyComplete();
        verify(outbox, never()).acknowledge(any());
        verify(outbox, times(2)).claimNext();
        assertThat(metrics.counter("order.outbox.deliveries", "result", "failure").count()).isOne();
    }
}
