package com.example.ordertracking.adapter.in.rest.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

public record PackOrdersRequest(
        @NotNull @Size(min = 1, max = 25)
        List<@NotBlank @Size(max = 128) @Pattern(regexp = RegisterOrderRequest.ID_PATTERN) String> orderIds,
        @NotBlank @Size(max = 1000) String note
) {
    // Valider tout le lot avant d'écrire. Un doublon ne doit jamais provoquer deux transitions.
    @AssertTrue(message = "Order IDs must be unique")
    public boolean isUniqueSelection() {
        return orderIds == null || orderIds.stream().distinct().count() == orderIds.size();
    }
}
