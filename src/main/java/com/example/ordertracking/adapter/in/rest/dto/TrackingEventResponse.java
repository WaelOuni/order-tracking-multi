package com.example.ordertracking.adapter.in.rest.dto;

import com.example.ordertracking.domain.model.Shipment;

import java.time.Instant;

public record TrackingEventResponse(String status, Instant occurredAt, String note, Shipment shipment) {
}
