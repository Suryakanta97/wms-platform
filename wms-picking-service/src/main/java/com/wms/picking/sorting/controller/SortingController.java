package com.wms.picking.sorting.controller;

import com.wms.common.api.ApiResponse;
import com.wms.picking.sorting.dto.CreateSortSessionRequest;
import com.wms.picking.sorting.dto.ScanSortItemRequest;
import com.wms.picking.sorting.model.SortSession;
import com.wms.picking.sorting.service.SortingService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/picking/sorting")
@RequiredArgsConstructor
public class SortingController {

    private final SortingService sortingService;

    @PostMapping("/sessions")
    public ResponseEntity<ApiResponse<SortSession>> createSession(
            @Valid @RequestBody CreateSortSessionRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                sortingService.createSortSession(request), "Sortation session created"));
    }

    @GetMapping("/sessions")
    public ResponseEntity<ApiResponse<List<SortSession>>> listSessions(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String waveNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                sortingService.listSessions(status, waveNumber), "Sortation sessions retrieved"));
    }

    @GetMapping("/sessions/{sessionNumber}")
    public ResponseEntity<ApiResponse<SortSession>> getSession(@PathVariable String sessionNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                sortingService.getBySessionNumber(sessionNumber), "Sortation session retrieved"));
    }

    @PostMapping("/sessions/{sessionNumber}/scan")
    public ResponseEntity<ApiResponse<SortSession>> scanItem(
            @PathVariable String sessionNumber,
            @Valid @RequestBody ScanSortItemRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                sortingService.scanAndSortItem(sessionNumber, request), "Item scanned into sort cubby"));
    }

    @PostMapping("/sessions/{sessionNumber}/cancel")
    public ResponseEntity<ApiResponse<SortSession>> cancelSession(
            @PathVariable String sessionNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String reason = body != null ? body.get("reason") : "Cancelled";
        return ResponseEntity.ok(ApiResponse.ok(
                sortingService.cancelSession(sessionNumber, reason), "Sortation session cancelled"));
    }
}