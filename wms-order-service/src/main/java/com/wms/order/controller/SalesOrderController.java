package com.wms.order.controller;

import com.wms.common.api.ApiResponse;
import com.wms.order.model.SalesOrder;
import com.wms.order.service.SalesOrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/v1/orders")
@RequiredArgsConstructor
public class SalesOrderController {
    private final SalesOrderService service;

    @PostMapping
    public ResponseEntity<ApiResponse<SalesOrder>> create(@RequestBody SalesOrder request) {
        return ResponseEntity.ok(ApiResponse.ok(service.create(request), "SalesOrder created successfully"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<SalesOrder>>> list() {
        return ResponseEntity.ok(ApiResponse.ok(service.findAllForCurrentTenant(), "Fetched tenant records"));
    }
}
