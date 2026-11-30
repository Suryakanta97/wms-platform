package com.wms.inbound.po.controller;

import com.wms.common.api.ApiResponse;
import com.wms.inbound.po.dto.PoApprovalRequest;
import com.wms.inbound.po.dto.PoCancelRequest;
import com.wms.inbound.po.model.PurchaseOrder;
import com.wms.inbound.po.service.PurchaseOrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/inbound/purchase-orders")
@RequiredArgsConstructor
public class PurchaseOrderController {

    private final PurchaseOrderService poService;

    @PostMapping
    public ResponseEntity<ApiResponse<PurchaseOrder>> create(
            @Valid @RequestBody PurchaseOrder request,
            @RequestParam(defaultValue = "false") boolean autoApprove) {
        return ResponseEntity.ok(ApiResponse.ok(
                poService.createPurchaseOrder(request, autoApprove), "Purchase Order created"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<PurchaseOrder>>> list(
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(
                poService.listPurchaseOrders(status), "Purchase Orders retrieved"));
    }

    @GetMapping("/{poNumber}")
    public ResponseEntity<ApiResponse<PurchaseOrder>> getByNumber(@PathVariable String poNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                poService.getPurchaseOrder(poNumber), "Purchase Order retrieved"));
    }

    @PostMapping("/{poNumber}/approve")
    public ResponseEntity<ApiResponse<PurchaseOrder>> approve(
            @PathVariable String poNumber,
            @Valid @RequestBody PoApprovalRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                poService.approvePurchaseOrder(poNumber, request), "Purchase Order approved"));
    }

    @PostMapping("/{poNumber}/cancel")
    public ResponseEntity<ApiResponse<PurchaseOrder>> cancel(
            @PathVariable String poNumber,
            @Valid @RequestBody PoCancelRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                poService.cancelPurchaseOrder(poNumber, request), "Purchase Order cancelled"));
    }
}