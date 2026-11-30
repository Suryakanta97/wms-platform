package com.wms.shipping.controller;

import com.wms.common.api.ApiResponse;
import com.wms.shipping.model.Shipment;
import com.wms.shipping.service.ShipmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/v1/shipments")
@RequiredArgsConstructor
public class ShipmentController {
    private final ShipmentService service;

    @PostMapping
    public ResponseEntity<ApiResponse<Shipment>> create(@RequestBody Shipment request) {
        return ResponseEntity.ok(ApiResponse.ok(service.create(request), "Shipment created successfully"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<Shipment>>> list() {
        return ResponseEntity.ok(ApiResponse.ok(service.findAllForCurrentTenant(), "Fetched tenant records"));
    }
}
