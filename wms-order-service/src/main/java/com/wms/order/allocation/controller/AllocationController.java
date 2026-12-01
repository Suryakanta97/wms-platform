package com.wms.order.allocation.controller;

import com.wms.common.api.ApiResponse;
import com.wms.order.allocation.dto.AllocateOrderRequest;
import com.wms.order.allocation.dto.AllocationExecutionResult;
import com.wms.order.allocation.model.OrderAllocation;
import com.wms.order.allocation.service.AllocationEngineService;
import com.wms.order.sales.model.SalesOrder;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/orders/allocations")
@RequiredArgsConstructor
public class AllocationController {

    private final AllocationEngineService allocationService;

    @PostMapping("/{orderNumber}")
    public ResponseEntity<ApiResponse<AllocationExecutionResult>> allocateOrder(
            @PathVariable String orderNumber,
            @RequestBody(required = false) AllocateOrderRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                allocationService.allocateOrder(orderNumber, request), "Order allocation executed"));
    }

    @PostMapping("/run-batch")
    public ResponseEntity<ApiResponse<List<AllocationExecutionResult>>> allocateBatch(
            @RequestBody(required = false) AllocateOrderRequest request) {
        List<AllocationExecutionResult> results = allocationService.allocateAllEligibleOrders(request);
        return ResponseEntity.ok(ApiResponse.ok(
                results, "Batch allocation executed for " + results.size() + " order(s)"));
    }

    @PostMapping("/{orderNumber}/deallocate")
    public ResponseEntity<ApiResponse<SalesOrder>> deallocate(
            @PathVariable String orderNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String operatorId = body != null ? body.getOrDefault("operatorId", "SUPERVISOR") : "SUPERVISOR";
        return ResponseEntity.ok(ApiResponse.ok(
                allocationService.deallocateOrder(orderNumber, operatorId), "Order deallocated and stock unreserved"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<OrderAllocation>>> list(
            @RequestParam(required = false) String orderNumber,
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(
                allocationService.listAllocations(orderNumber, status), "Order allocations retrieved"));
    }
}