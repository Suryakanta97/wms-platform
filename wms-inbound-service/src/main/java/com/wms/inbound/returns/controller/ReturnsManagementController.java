package com.wms.inbound.returns.controller;

import com.wms.common.api.ApiResponse;
import com.wms.inbound.returns.dto.CreateRmaRequest;
import com.wms.inbound.returns.dto.ReceiveReturnRequest;
import com.wms.inbound.returns.dto.ReturnDispositionRequest;
import com.wms.inbound.returns.model.ReturnAuthorization;
import com.wms.inbound.returns.service.ReturnsManagementService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/inbound/returns")
@RequiredArgsConstructor
public class ReturnsManagementController {

    private final ReturnsManagementService returnsService;

    @PostMapping("/rmas")
    public ResponseEntity<ApiResponse<ReturnAuthorization>> createRma(
            @Valid @RequestBody CreateRmaRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                returnsService.createRma(request), "Return Merchandise Authorization (RMA) created"));
    }

    @GetMapping("/rmas")
    public ResponseEntity<ApiResponse<List<ReturnAuthorization>>> listRmas(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String customerCode,
            @RequestParam(required = false) String originalOrderNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                returnsService.listRmas(status, customerCode, originalOrderNumber), "RMAs retrieved"));
    }

    @GetMapping("/rmas/{rmaNumber}")
    public ResponseEntity<ApiResponse<ReturnAuthorization>> getRma(@PathVariable String rmaNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                returnsService.getByRmaNumber(rmaNumber), "RMA retrieved"));
    }

    @PostMapping("/rmas/{rmaNumber}/receive")
    public ResponseEntity<ApiResponse<ReturnAuthorization>> receiveAtDock(
            @PathVariable String rmaNumber,
            @Valid @RequestBody ReceiveReturnRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                returnsService.receiveReturnAtDock(rmaNumber, request), "Returned items received at dock"));
    }

    @PostMapping("/rmas/{rmaNumber}/disposition")
    public ResponseEntity<ApiResponse<ReturnAuthorization>> recordDisposition(
            @PathVariable String rmaNumber,
            @Valid @RequestBody ReturnDispositionRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                returnsService.recordInspectionAndDisposition(rmaNumber, request),
                "Return inspection & disposition completed"));
    }

    @PostMapping("/rmas/{rmaNumber}/approve-credit")
    public ResponseEntity<ApiResponse<ReturnAuthorization>> approveCredit(
            @PathVariable String rmaNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String supervisorId = body != null ? body.getOrDefault("supervisorId", "FIN_SUPERVISOR") : "FIN_SUPERVISOR";
        String creditMemoRef = body != null ? body.get("creditMemoReference") : null;
        return ResponseEntity.ok(ApiResponse.ok(
                returnsService.approveCreditAndClose(rmaNumber, supervisorId, creditMemoRef),
                "Customer credit memo approved and RMA closed"));
    }

    @PostMapping("/rmas/{rmaNumber}/cancel")
    public ResponseEntity<ApiResponse<ReturnAuthorization>> cancelRma(
            @PathVariable String rmaNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String reason = body != null ? body.get("reason") : "Cancelled";
        return ResponseEntity.ok(ApiResponse.ok(
                returnsService.cancelRma(rmaNumber, reason), "RMA cancelled"));
    }
}