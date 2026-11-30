package com.wms.inbound.controller;

import com.wms.common.api.ApiResponse;
import com.wms.inbound.model.AsnReceipt;
import com.wms.inbound.service.AsnReceiptService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/v1/inbound/asns")
@RequiredArgsConstructor
public class AsnReceiptController {
    private final AsnReceiptService service;

    @PostMapping
    public ResponseEntity<ApiResponse<AsnReceipt>> create(@RequestBody AsnReceipt request) {
        return ResponseEntity.ok(ApiResponse.ok(service.create(request), "AsnReceipt created successfully"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<AsnReceipt>>> list() {
        return ResponseEntity.ok(ApiResponse.ok(service.findAllForCurrentTenant(), "Fetched tenant records"));
    }
}
