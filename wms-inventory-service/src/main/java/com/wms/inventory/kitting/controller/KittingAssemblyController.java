package com.wms.inventory.kitting.controller;

import com.wms.common.api.ApiResponse;
import com.wms.inventory.kitting.dto.CompleteKittingWorkOrderRequest;
import com.wms.inventory.kitting.dto.CreateKitBomRequest;
import com.wms.inventory.kitting.dto.CreateKittingWorkOrderRequest;
import com.wms.inventory.kitting.dto.KitAvailabilityCheckDto;
import com.wms.inventory.kitting.model.KitBillOfMaterials;
import com.wms.inventory.kitting.model.KittingWorkOrder;
import com.wms.inventory.kitting.service.KittingAssemblyService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/inventory/kitting")
@RequiredArgsConstructor
public class KittingAssemblyController {

    private final KittingAssemblyService kittingService;

    // --- Bill of Materials (BOM) Recipes & ATP Buildability ---
    @PostMapping("/boms")
    public ResponseEntity<ApiResponse<KitBillOfMaterials>> createBom(
            @Valid @RequestBody CreateKitBomRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                kittingService.createBom(request), "Kit Bill of Materials (BOM) created"));
    }

    @GetMapping("/boms")
    public ResponseEntity<ApiResponse<List<KitBillOfMaterials>>> listBoms(
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(
                kittingService.listBoms(status), "Kit BOM recipes retrieved"));
    }

    @GetMapping("/boms/{bomCode}")
    public ResponseEntity<ApiResponse<KitBillOfMaterials>> getBom(@PathVariable String bomCode) {
        return ResponseEntity.ok(ApiResponse.ok(
                kittingService.getBomByCode(bomCode), "Kit BOM recipe retrieved"));
    }

    @GetMapping("/boms/{bomCodeOrKitSku}/availability")
    public ResponseEntity<ApiResponse<KitAvailabilityCheckDto>> checkAvailability(
            @PathVariable String bomCodeOrKitSku,
            @RequestParam(defaultValue = "1.0") double requestedQty) {
        return ResponseEntity.ok(ApiResponse.ok(
                kittingService.checkKitAvailability(bomCodeOrKitSku, requestedQty),
                "Kit component ATP buildability evaluated"));
    }

    // --- Kitting & De-Kitting Work Orders ---
    @PostMapping("/work-orders")
    public ResponseEntity<ApiResponse<KittingWorkOrder>> createWorkOrder(
            @Valid @RequestBody CreateKittingWorkOrderRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                kittingService.createWorkOrder(request),
                "Kitting / De-kitting work order created and stock allocated"));
    }

    @GetMapping("/work-orders")
    public ResponseEntity<ApiResponse<List<KittingWorkOrder>>> listWorkOrders(
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(
                kittingService.listWorkOrders(status), "Kitting work orders retrieved"));
    }

    @GetMapping("/work-orders/{workOrderNumber}")
    public ResponseEntity<ApiResponse<KittingWorkOrder>> getWorkOrder(@PathVariable String workOrderNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                kittingService.getWorkOrderByNumber(workOrderNumber), "Kitting work order retrieved"));
    }

    @PostMapping("/work-orders/{workOrderNumber}/start")
    public ResponseEntity<ApiResponse<KittingWorkOrder>> startWorkOrder(
            @PathVariable String workOrderNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String operatorId = body != null ? body.get("operatorId") : null;
        return ResponseEntity.ok(ApiResponse.ok(
                kittingService.startWorkOrder(workOrderNumber, operatorId),
                "Kitting work order started at assembly station"));
    }

    @PostMapping("/work-orders/{workOrderNumber}/complete")
    public ResponseEntity<ApiResponse<KittingWorkOrder>> completeWorkOrder(
            @PathVariable String workOrderNumber,
            @Valid @RequestBody CompleteKittingWorkOrderRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                kittingService.completeWorkOrder(workOrderNumber, request),
                "Kitting / De-kitting work order completed and inventory updated"));
    }

    @PostMapping("/work-orders/{workOrderNumber}/cancel")
    public ResponseEntity<ApiResponse<KittingWorkOrder>> cancelWorkOrder(
            @PathVariable String workOrderNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String reason = body != null ? body.get("reason") : "Cancelled";
        return ResponseEntity.ok(ApiResponse.ok(
                kittingService.cancelWorkOrder(workOrderNumber, reason),
                "Kitting work order cancelled and reservations released"));
    }
}