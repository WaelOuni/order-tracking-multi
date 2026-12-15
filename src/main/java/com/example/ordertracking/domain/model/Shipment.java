package com.example.ordertracking.domain.model;

/** La référence est opaque. Un numéro peut contenir des lettres ou commencer par zéro. */
public record Shipment(String carrier, String trackingNumber) {
    public Shipment {
        if (carrier == null || carrier.isBlank() || carrier.length() > 80
                || trackingNumber == null || trackingNumber.isBlank() || trackingNumber.length() > 100) {
            throw new InvalidShipment("Provide a carrier (1–80 characters) and tracking number (1–100 characters)");
        }
        carrier = carrier.strip();
        trackingNumber = trackingNumber.strip();
    }

    public static final class InvalidShipment extends RuntimeException {
        public InvalidShipment(String message) {
            super(message);
        }
    }
}
