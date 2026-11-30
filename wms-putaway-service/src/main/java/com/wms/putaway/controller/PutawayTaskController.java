package com.wms.putaway.controller;

import com.wms.common.api.ApiResponse;
import com.wms.putaway.model.PutawayTask;
import com.wms.putaway.service.PutawayTaskService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/v1/putaway/tasks")
@RequiredArgsConstructor
public class PutawayTaskController {
    private final PutawayTaskService service;

    @PostMapping
    public ResponseEntity<ApiResponse<PutawayTask>> create(@RequestBody PutawayTask request) {
        return ResponseEntity.ok(ApiResponse.ok(service.create(request), "PutawayTask created successfully"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<PutawayTask>>> list() {
        return ResponseEntity.ok(ApiResponse.ok(service.findAllForCurrentTenant(), "Fetched tenant records"));
    }
}
