package com.wms.picking.pickslip.controller;

import com.wms.common.api.ApiResponse;
import com.wms.picking.pickslip.dto.GeneratePickSlipRequest;
import com.wms.picking.pickslip.dto.PickNextTaskRequest;
import com.wms.picking.pickslip.dto.PickNextTaskResponse;
import com.wms.picking.pickslip.model.PickSlipDocument;
import com.wms.picking.pickslip.service.PickNextAndSlipService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/picking")
@RequiredArgsConstructor
public class PickNextAndSlipController {

    private final PickNextAndSlipService pickNextAndSlipService;

    // --- Pick Next Task Engine ---
    @PostMapping("/next-task")
    public ResponseEntity<ApiResponse<PickNextTaskResponse>> getNextPickTask(
            @Valid @RequestBody PickNextTaskRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                pickNextAndSlipService.assignNextPickTask(request),
                "Next pick task evaluated"));
    }

    // --- Warehouse Pick Slip Generation & Handover ---
    @PostMapping("/pickslips/generate")
    public ResponseEntity<ApiResponse<PickSlipDocument>> generatePickSlip(
            @RequestBody(required = false) GeneratePickSlipRequest request) {
        GeneratePickSlipRequest effective = request != null ? request : new GeneratePickSlipRequest();
        return ResponseEntity.ok(ApiResponse.ok(
                pickNextAndSlipService.generatePickSlip(effective),
                "Serpentine-ordered warehouse Pick Slip generated"));
    }

    @GetMapping("/pickslips")
    public ResponseEntity<ApiResponse<List<PickSlipDocument>>> listPickSlips(
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(
                pickNextAndSlipService.listPickSlips(status),
                "Pick slips retrieved"));
    }

    @GetMapping("/pickslips/{pickSlipNumber}")
    public ResponseEntity<ApiResponse<PickSlipDocument>> getPickSlip(@PathVariable String pickSlipNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                pickNextAndSlipService.getPickSlipByNumber(pickSlipNumber),
                "Pick slip retrieved"));
    }

    @GetMapping(value = "/pickslips/{pickSlipNumber}/printable", produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<String> getPrintablePickSlip(@PathVariable String pickSlipNumber) {
        PickSlipDocument slip = pickNextAndSlipService.getPickSlipByNumber(pickSlipNumber);
        return ResponseEntity.ok(slip.getPrintableHandoverSheet());
    }

    @PostMapping("/pickslips/{pickSlipNumber}/handover")
    public ResponseEntity<ApiResponse<PickSlipDocument>> handoverPickSlip(
            @PathVariable String pickSlipNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String pickerId = body != null ? body.get("pickerOperatorId") : null;
        return ResponseEntity.ok(ApiResponse.ok(
                pickNextAndSlipService.markHandedOverToPicker(pickSlipNumber, pickerId),
                "Pick slip handed over to warehouse picker"));
    }
}