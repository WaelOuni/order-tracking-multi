package com.example.ordertracking.adapter.out.kafka;

import com.example.ordertracking.application.port.out.OrderEvent;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;

import static org.mockito.Mockito.*;

class KafkaOrderEventPublisherTest {
    private final KafkaTemplate<String, OrderEvent> kafka = mock();
    private final KafkaOrderEventPublisher publisher = new KafkaOrderEventPublisher(kafka, "orders");
    private final OrderEvent event = new OrderEvent("o-1", "c-1", "PACKED", Instant.EPOCH, "event-2", 2);

    @Test
    void waitsForTheAcknowledgementAndPropagatesAsynchronousFailure() {
        var ack = new CompletableFuture<SendResult<String, OrderEvent>>();
        when(kafka.send("orders", "o-1", event)).thenReturn(ack);
        var publication = publisher.publishStatusChanged(event);
        verifyNoInteractions(kafka);
        StepVerifier.create(publication)
                .then(() -> ack.completeExceptionally(new IllegalStateException("broker unavailable")))
                .expectErrorMessage("broker unavailable").verify(Duration.ofSeconds(3));
        verify(kafka).send("orders", "o-1", event);
    }

    @Test
    void forwardsSynchronousSendErrorsAsSignals() {
        when(kafka.send("orders", "o-1", event)).thenThrow(new IllegalArgumentException("bad config"));
        StepVerifier.create(publisher.publishStatusChanged(event)).expectErrorMessage("bad config")
                .verify(Duration.ofSeconds(3));
    }
}
