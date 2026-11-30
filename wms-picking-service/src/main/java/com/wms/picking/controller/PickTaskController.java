package com.wms.picking.controller;

import com.wms.common.api.ApiResponse;
import com.wms.picking.model.PickTask;
import com.wms.picking.service.PickTaskService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/v1/picking/tasks")
@RequiredArgsConstructor
public class PickTaskController {
    private final PickTaskService service;

    @PostMapping
    public ResponseEntity<ApiResponse<PickTask>> create(@RequestBody PickTask request) {
        return ResponseEntity.ok(ApiResponse.ok(service.create(request), "PickTask created successfully"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<PickTask>>> list() {
        return ResponseEntity.ok(ApiResponse.ok(service.findAllForCurrentTenant(), "Fetched tenant records"));
    }
}
