package com.wms.picking.packing.controller;

import com.wms.common.api.ApiResponse;
import com.wms.picking.packing.dto.CloseSealCartonRequest;
import com.wms.picking.packing.dto.OpenPackSessionRequest;
import com.wms.picking.packing.dto.ScanPackItemRequest;
import com.wms.picking.packing.model.PackOrderSession;
import com.wms.picking.packing.service.PackingExecutionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/picking/packing")
@RequiredArgsConstructor
public class PackingController {

    private final PackingExecutionService packingService;

    @PostMapping("/sessions")
    public ResponseEntity<ApiResponse<PackOrderSession>> openSession(
            @Valid @RequestBody OpenPackSessionRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                packingService.openPackSession(request), "Pack session opened"));
    }

    @GetMapping("/sessions")
    public ResponseEntity<ApiResponse<List<PackOrderSession>>> listSessions(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String packStationCode) {
        return ResponseEntity.ok(ApiResponse.ok(
                packingService.listSessions(status, packStationCode), "Pack sessions retrieved"));
    }

    @GetMapping("/sessions/{sessionNumber}")
    public ResponseEntity<ApiResponse<PackOrderSession>> getSession(@PathVariable String sessionNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                packingService.getBySessionNumber(sessionNumber), "Pack session retrieved"));
    }

    @PostMapping("/sessions/{sessionNumber}/scan-item")
    public ResponseEntity<ApiResponse<PackOrderSession>> scanItem(
            @PathVariable String sessionNumber,
            @Valid @RequestBody ScanPackItemRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                packingService.scanAndPackItem(sessionNumber, request), "Item scanned and verified into carton"));
    }

    @PostMapping("/sessions/{sessionNumber}/close-carton")
    public ResponseEntity<ApiResponse<PackOrderSession>> closeCarton(
            @PathVariable String sessionNumber,
            @Valid @RequestBody CloseSealCartonRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                packingService.closeAndSealCarton(sessionNumber, request), "Carton weighed, closed, and sealed"));
    }

    @PostMapping("/sessions/{sessionNumber}/reopen-carton")
    public ResponseEntity<ApiResponse<PackOrderSession>> reopenCarton(
            @PathVariable String sessionNumber,
            @RequestBody Map<String, String> body) {
        String cartonLpn = body.get("cartonLpn");
        String operatorId = body.getOrDefault("operatorId", "OP_PACK_01");
        return ResponseEntity.ok(ApiResponse.ok(
                packingService.reopenCarton(sessionNumber, cartonLpn, operatorId), "Carton reopened"));
    }

    @PostMapping("/sessions/{sessionNumber}/complete")
    public ResponseEntity<ApiResponse<PackOrderSession>> completeSession(
            @PathVariable String sessionNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String operatorId = body != null ? body.getOrDefault("operatorId", "OP_PACK_01") : "OP_PACK_01";
        return ResponseEntity.ok(ApiResponse.ok(
                packingService.completePackSession(sessionNumber, operatorId), "Order packing completed and sealed"));
    }
}