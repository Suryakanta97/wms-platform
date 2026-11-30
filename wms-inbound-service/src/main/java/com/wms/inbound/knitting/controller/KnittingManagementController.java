package com.wms.inbound.knitting.controller;

import com.wms.common.api.ApiResponse;
import com.wms.inbound.knitting.dto.CompleteKnittingOrderRequest;
import com.wms.inbound.knitting.dto.ProduceRollsRequest;
import com.wms.inbound.knitting.dto.YarnIssueRequest;
import com.wms.inbound.knitting.model.KnittingOrder;
import com.wms.inbound.knitting.service.KnittingManagementService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/inbound/knitting")
@RequiredArgsConstructor
public class KnittingManagementController {

    private final KnittingManagementService knittingService;

    @PostMapping("/orders")
    public ResponseEntity<ApiResponse<KnittingOrder>> createOrder(
            @Valid @RequestBody KnittingOrder request) {
        return ResponseEntity.ok(ApiResponse.ok(
                knittingService.createKnittingOrder(request), "Knitting order created"));
    }

    @GetMapping("/orders")
    public ResponseEntity<ApiResponse<List<KnittingOrder>>> listOrders(
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(
                knittingService.listKnittingOrders(status), "Knitting orders retrieved"));
    }

    @GetMapping("/orders/{knittingOrderNumber}")
    public ResponseEntity<ApiResponse<KnittingOrder>> getOrder(@PathVariable String knittingOrderNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                knittingService.getByOrderNumber(knittingOrderNumber), "Knitting order retrieved"));
    }

    @PostMapping("/orders/{knittingOrderNumber}/issue-yarn")
    public ResponseEntity<ApiResponse<KnittingOrder>> issueYarn(
            @PathVariable String knittingOrderNumber,
            @Valid @RequestBody YarnIssueRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                knittingService.issueYarn(knittingOrderNumber, request), "Raw yarn issued to knitting floor"));
    }

    @PostMapping("/orders/{knittingOrderNumber}/produce-rolls")
    public ResponseEntity<ApiResponse<KnittingOrder>> produceRolls(
            @PathVariable String knittingOrderNumber,
            @Valid @RequestBody ProduceRollsRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                knittingService.recordRollProduction(knittingOrderNumber, request), "Greige fabric rolls generated"));
    }

    @PostMapping("/orders/{knittingOrderNumber}/complete")
    public ResponseEntity<ApiResponse<KnittingOrder>> completeOrder(
            @PathVariable String knittingOrderNumber,
            @Valid @RequestBody CompleteKnittingOrderRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                knittingService.completeKnittingOrder(knittingOrderNumber, request), "Knitting order completed"));
    }
}