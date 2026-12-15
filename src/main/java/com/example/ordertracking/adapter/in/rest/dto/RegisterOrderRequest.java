package com.example.ordertracking.adapter.in.rest.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterOrderRequest(
        @NotBlank @Size(max = 128) @Pattern(regexp = RegisterOrderRequest.ID_PATTERN) String orderId,
        @NotBlank @Size(max = 128) String customerId
) {
    static final String ID_PATTERN = "(?!\\.{1,2}$)[^\\p{Cntrl}/\\\\?#]+";
}
