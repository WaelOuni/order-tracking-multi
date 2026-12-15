package com.example.ordertracking.adapter.in.rest;

import com.example.ordertracking.adapter.in.rest.dto.OrderResponse;
import com.example.ordertracking.adapter.in.rest.dto.PackOrdersRequest;
import com.example.ordertracking.adapter.in.rest.dto.RegisterOrderRequest;
import com.example.ordertracking.adapter.in.rest.dto.UpdateOrderStatusRequest;
import com.example.ordertracking.application.port.in.ListOrdersUseCase;
import com.example.ordertracking.application.port.in.RegisterOrderUseCase;
import com.example.ordertracking.application.port.in.TrackOrderUseCase;
import com.example.ordertracking.application.port.in.UpdateOrderStatusUseCase;
import com.example.ordertracking.application.port.out.OrderSearchQuery;
import com.example.ordertracking.domain.model.OrderStatus;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/orders")
public class OrderTrackingController {
    private final RegisterOrderUseCase register;
    private final TrackOrderUseCase track;
    private final UpdateOrderStatusUseCase update;
    private final ListOrdersUseCase list;
    private final OrderRestMapper mapper;

    public OrderTrackingController(RegisterOrderUseCase register, TrackOrderUseCase track,
                                   UpdateOrderStatusUseCase update, ListOrdersUseCase list, OrderRestMapper mapper) {
        this.register = register;
        this.track = track;
        this.update = update;
        this.list = list;
        this.mapper = mapper;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<OrderResponse> register(@Valid @RequestBody RegisterOrderRequest request) {
        return register.register(request.orderId(), request.customerId()).map(mapper::toResponse);
    }

    @GetMapping("/{id}")
    public Mono<OrderResponse> track(@PathVariable String id) {
        return track.getById(id).map(mapper::toResponse);
    }

    // Le même Flux conserve le tableau JSON du client React ou s'écrit ligne par ligne en NDJSON.
    @GetMapping(produces = {MediaType.APPLICATION_JSON_VALUE, MediaType.APPLICATION_NDJSON_VALUE})
    public Flux<OrderResponse> list(@RequestParam(required = false) String orderId,
                                    @RequestParam(required = false) String customerId,
                                    @RequestParam(required = false) String status,
                                    @RequestParam(required = false) Instant updatedFrom,
                                    @RequestParam(required = false) Instant updatedTo,
                                    @RequestParam(defaultValue = "0") int page,
                                    @RequestParam(defaultValue = "50") int size,
                                    @RequestParam(defaultValue = "updatedAt") String sortBy,
                                    @RequestParam(defaultValue = "desc") String sortDir) {
        var query = new OrderSearchQuery(orderId, customerId, status, updatedFrom, updatedTo, page, size, sortBy, sortDir);
        return list.listOrders(query).map(mapper::toResponse);
    }

    // Deux segments évitent de masquer un identifiant existant tel que "stats".
    @GetMapping("/stats/by-status")
    public Mono<Map<OrderStatus, Long>> counts() {
        return list.countByStatus();
    }

    @PostMapping(path = "/batch/pack", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Mono<List<UpdateOrderStatusUseCase.PackingResult>> pack(@Valid @RequestBody PackOrdersRequest request) {
        // Le lot est borné à 25. Attendre la fin avant d'envoyer le 200 en cas de panne technique.
        return update.packOrders(request.orderIds(), request.note()).collectList();
    }

    @PutMapping(path = "/{id}/status", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Mono<OrderResponse> updateStatus(@PathVariable String id, @Valid @RequestBody UpdateOrderStatusRequest request) {
        return update.updateStatus(id, request.status(), request.note(), request.toShipment())
                .map(mapper::toResponse);
    }
}
