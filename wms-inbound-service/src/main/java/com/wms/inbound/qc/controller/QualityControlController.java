package com.wms.inbound.qc.controller;

import com.wms.common.api.ApiResponse;
import com.wms.inbound.qc.dto.CreateInspectionRequest;
import com.wms.inbound.qc.dto.QcDecisionRequest;
import com.wms.inbound.qc.model.QualityInspection;
import com.wms.inbound.qc.service.QualityControlService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/inbound/qc")
@RequiredArgsConstructor
public class QualityControlController {

    private final QualityControlService qcService;

    @PostMapping("/inspections")
    public ResponseEntity<ApiResponse<QualityInspection>> create(
            @Valid @RequestBody CreateInspectionRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                qcService.createInspection(request), "QC inspection order created"));
    }

    @GetMapping("/inspections")
    public ResponseEntity<ApiResponse<List<QualityInspection>>> list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String grnNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                qcService.listInspections(status, grnNumber), "QC inspections retrieved"));
    }

    @GetMapping("/inspections/{inspectionNumber}")
    public ResponseEntity<ApiResponse<QualityInspection>> getByNumber(@PathVariable String inspectionNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                qcService.getByInspectionNumber(inspectionNumber), "QC inspection retrieved"));
    }

    @PostMapping("/inspections/{inspectionNumber}/start")
    public ResponseEntity<ApiResponse<QualityInspection>> start(
            @PathVariable String inspectionNumber,
            @RequestBody Map<String, String> body) {
        String inspectorId = body.getOrDefault("inspectorId", "QC_INSPECTOR");
        return ResponseEntity.ok(ApiResponse.ok(
                qcService.startInspection(inspectionNumber, inspectorId), "QC inspection started"));
    }

    @PostMapping("/inspections/{inspectionNumber}/decision")
    public ResponseEntity<ApiResponse<QualityInspection>> decide(
            @PathVariable String inspectionNumber,
            @Valid @RequestBody QcDecisionRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                qcService.recordDecision(inspectionNumber, request), "QC decision recorded"));
    }

    @PostMapping("/inspections/{inspectionNumber}/release-hold")
    public ResponseEntity<ApiResponse<QualityInspection>> releaseHold(
            @PathVariable String inspectionNumber,
            @RequestBody Map<String, String> body) {
        String inspectorId = body.getOrDefault("inspectorId", "QC_SUPERVISOR");
        String remarks = body.get("remarks");
        return ResponseEntity.ok(ApiResponse.ok(
                qcService.releaseHold(inspectionNumber, inspectorId, remarks), "QC hold released"));
    }
}