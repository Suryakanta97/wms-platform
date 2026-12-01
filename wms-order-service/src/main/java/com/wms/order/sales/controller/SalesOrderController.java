package com.wms.order.sales.controller;

import com.wms.common.api.ApiResponse;
import com.wms.order.sales.dto.CancelSalesOrderRequest;
import com.wms.order.sales.dto.CreateSalesOrderRequest;
import com.wms.order.sales.dto.UpdateOrderRoutingAndHoldRequest;
import com.wms.order.sales.model.SalesOrder;
import com.wms.order.sales.service.SalesOrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/orders")
@RequiredArgsConstructor
public class SalesOrderController {

    private final SalesOrderService orderService;

    @PostMapping
    public ResponseEntity<ApiResponse<SalesOrder>> create(@Valid @RequestBody CreateSalesOrderRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                orderService.createSalesOrder(request), "Sales order created"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<SalesOrder>>> list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String customerCode,
            @RequestParam(required = false) String waveId) {
        return ResponseEntity.ok(ApiResponse.ok(
                orderService.listOrders(status, customerCode, waveId), "Sales orders retrieved"));
    }

    @GetMapping("/allocation-eligible")
    public ResponseEntity<ApiResponse<List<SalesOrder>>> allocationEligible() {
        return ResponseEntity.ok(ApiResponse.ok(
                orderService.findAllocationEligibleOrders(), "Allocation-eligible sales orders retrieved"));
    }

    @GetMapping("/{orderNumber}")
    public ResponseEntity<ApiResponse<SalesOrder>> getByNumber(@PathVariable String orderNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                orderService.getByOrderNumber(orderNumber), "Sales order retrieved"));
    }

    @PostMapping("/{orderNumber}/release")
    public ResponseEntity<ApiResponse<SalesOrder>> release(@PathVariable String orderNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                orderService.releaseForAllocation(orderNumber), "Sales order released for allocation"));
    }

    @PostMapping("/{orderNumber}/hold")
    public ResponseEntity<ApiResponse<SalesOrder>> hold(
            @PathVariable String orderNumber,
            @RequestBody(required = false) UpdateOrderRoutingAndHoldRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                orderService.placeOnHold(orderNumber, request), "Sales order placed on hold"));
    }

    @PatchMapping("/{orderNumber}/routing")
    public ResponseEntity<ApiResponse<SalesOrder>> updateRouting(
            @PathVariable String orderNumber,
            @RequestBody UpdateOrderRoutingAndHoldRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                orderService.updatePriorityAndRouting(orderNumber, request), "Order priority and carrier routing updated"));
    }

    @PostMapping("/{orderNumber}/cancel")
    public ResponseEntity<ApiResponse<SalesOrder>> cancel(
            @PathVariable String orderNumber,
            @Valid @RequestBody CancelSalesOrderRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                orderService.cancelOrder(orderNumber, request), "Sales order cancelled"));
    }
}