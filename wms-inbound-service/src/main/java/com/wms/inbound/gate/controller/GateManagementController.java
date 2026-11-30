package com.wms.inbound.gate.controller;

import com.wms.common.api.ApiResponse;
import com.wms.inbound.gate.dto.GateCheckInRequest;
import com.wms.inbound.gate.dto.GateCheckOutRequest;
import com.wms.inbound.gate.dto.WeighbridgeUpdateRequest;
import com.wms.inbound.gate.model.GateEntry;
import com.wms.inbound.gate.service.GateManagementService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/inbound/gate")
@RequiredArgsConstructor
public class GateManagementController {

    private final GateManagementService gateService;

    @PostMapping("/check-in")
    public ResponseEntity<ApiResponse<GateEntry>> checkIn(@Valid @RequestBody GateCheckInRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                gateService.recordGateIn(request), "Vehicle gate check-in recorded"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<GateEntry>>> list(@RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(
                gateService.listGateEntries(status), "Gate entries retrieved"));
    }

    @GetMapping("/{gateEntryNumber}")
    public ResponseEntity<ApiResponse<GateEntry>> getByNumber(@PathVariable String gateEntryNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                gateService.getByGateEntryNumber(gateEntryNumber), "Gate entry retrieved"));
    }

    @PostMapping("/{gateEntryNumber}/weighbridge")
    public ResponseEntity<ApiResponse<GateEntry>> updateWeighbridge(
            @PathVariable String gateEntryNumber,
            @RequestBody WeighbridgeUpdateRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                gateService.recordWeighbridge(gateEntryNumber, request), "Weighbridge weight recorded"));
    }

    @PostMapping("/{gateEntryNumber}/approve-exit")
    public ResponseEntity<ApiResponse<GateEntry>> approveExit(@PathVariable String gateEntryNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                gateService.approveForExit(gateEntryNumber), "Gate-Out pass generated"));
    }

    @PostMapping("/{gateEntryNumber}/check-out")
    public ResponseEntity<ApiResponse<GateEntry>> checkOut(
            @PathVariable String gateEntryNumber,
            @Valid @RequestBody GateCheckOutRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                gateService.recordGateOut(gateEntryNumber, request), "Vehicle gate check-out completed"));
    }
}