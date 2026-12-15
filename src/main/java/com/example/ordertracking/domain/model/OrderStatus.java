package com.example.ordertracking.domain.model;

public enum OrderStatus {
    CREATED,
    PACKED,
    SHIPPED,
    DELIVERED,
    CANCELLED,
    RETURN_REQUESTED,
    RETURNED,
    RETURN_DECLINED;

    public boolean canTransitionTo(OrderStatus target) {
        return OrderStatusTransitions.canTransition(this, target);
    }
}
