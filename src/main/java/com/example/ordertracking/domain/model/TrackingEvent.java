package com.example.ordertracking.domain.model;

import java.time.Instant;

/** Les anciens événements et les étapes sans expédition n'ont pas de champ shipment. */
public record TrackingEvent(String orderId, String status, Instant occurredAt, String note, Shipment shipment) {
}
