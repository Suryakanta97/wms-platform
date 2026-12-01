package com.wms.picking.cartonization.controller;

import com.wms.common.api.ApiResponse;
import com.wms.picking.cartonization.dto.OptimizeCartonizationRequest;
import com.wms.picking.cartonization.model.CartonType;
import com.wms.picking.cartonization.model.CartonizationPlan;
import com.wms.picking.cartonization.service.CartonizationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/picking/cartonization")
@RequiredArgsConstructor
public class CartonizationController {

    private final CartonizationService cartonizationService;

    // --- Customer Carton Master Endpoints ---
    @PostMapping("/carton-types")
    public ResponseEntity<ApiResponse<CartonType>> registerCartonType(@Valid @RequestBody CartonType cartonType) {
        return ResponseEntity.ok(ApiResponse.ok(
                cartonizationService.registerCartonType(cartonType), "Shipping carton type registered"));
    }

    @GetMapping("/carton-types")
    public ResponseEntity<ApiResponse<List<CartonType>>> listCartonTypes(
            @RequestParam(defaultValue = "true") boolean activeOnly) {
        return ResponseEntity.ok(ApiResponse.ok(
                cartonizationService.listCartonTypes(activeOnly), "Shipping carton types retrieved"));
    }

    // --- Cartonization Optimization Endpoints ---
    @PostMapping("/optimize")
    public ResponseEntity<ApiResponse<CartonizationPlan>> optimize(
            @Valid @RequestBody OptimizeCartonizationRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                cartonizationService.optimizeOrderCartons(request), "Cartonization plan generated"));
    }

    @GetMapping("/plans")
    public ResponseEntity<ApiResponse<List<CartonizationPlan>>> listPlans(
            @RequestParam(required = false) String waveNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                cartonizationService.listPlans(waveNumber), "Cartonization plans retrieved"));
    }

    @GetMapping("/plans/{planNumber}")
    public ResponseEntity<ApiResponse<CartonizationPlan>> getPlan(@PathVariable String planNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                cartonizationService.getByPlanNumber(planNumber), "Cartonization plan retrieved"));
    }

    @GetMapping("/orders/{orderNumber}/active-plan")
    public ResponseEntity<ApiResponse<CartonizationPlan>> getActivePlanForOrder(@PathVariable String orderNumber) {
        CartonizationPlan plan = cartonizationService.findActivePlanForOrder(orderNumber)
                .orElseThrow(() -> new IllegalArgumentException("No active cartonization plan for order: " + orderNumber));
        return ResponseEntity.ok(ApiResponse.ok(plan, "Active cartonization plan retrieved"));
    }
}