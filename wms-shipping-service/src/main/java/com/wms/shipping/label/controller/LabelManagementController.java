package com.wms.shipping.label.controller;

import com.wms.common.api.ApiResponse;
import com.wms.shipping.label.dto.GenerateCartonOrShippingLabelRequest;
import com.wms.shipping.label.dto.GeneratePalletLabelRequest;
import com.wms.shipping.label.dto.PrintActionRequest;
import com.wms.shipping.label.model.LabelTemplate;
import com.wms.shipping.label.model.ShippingLabel;
import com.wms.shipping.label.service.LabelManagementService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/shipping/labels")
@RequiredArgsConstructor
public class LabelManagementController {

    private final LabelManagementService labelService;

    // --- Label Templates ---
    @PostMapping("/templates")
    public ResponseEntity<ApiResponse<LabelTemplate>> createTemplate(@Valid @RequestBody LabelTemplate template) {
        return ResponseEntity.ok(ApiResponse.ok(
                labelService.saveTemplate(template), "Label template saved"));
    }

    @GetMapping("/templates")
    public ResponseEntity<ApiResponse<List<LabelTemplate>>> listTemplates(
            @RequestParam(required = false) String labelType) {
        return ResponseEntity.ok(ApiResponse.ok(
                labelService.listTemplates(labelType), "Label templates retrieved"));
    }

    // --- Carton, Shipping & Pallet Label Generation ---
    @PostMapping("/carton-or-shipping")
    public ResponseEntity<ApiResponse<ShippingLabel>> generateCartonOrShipping(
            @Valid @RequestBody GenerateCartonOrShippingLabelRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                labelService.generateCartonOrShippingLabel(request), "Carton/Shipping label generated"));
    }

    @PostMapping("/pallet")
    public ResponseEntity<ApiResponse<ShippingLabel>> generatePallet(
            @Valid @RequestBody GeneratePalletLabelRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                labelService.generatePalletLabel(request), "Master pallet label generated"));
    }

    // --- Query, Print Confirmation, Reprint & Void ---
    @GetMapping
    public ResponseEntity<ApiResponse<List<ShippingLabel>>> listLabels(
            @RequestParam(required = false) String orderNumber,
            @RequestParam(required = false) String targetLpn,
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(
                labelService.listLabels(orderNumber, targetLpn, status), "Shipping labels retrieved"));
    }

    @GetMapping("/{labelNumber}")
    public ResponseEntity<ApiResponse<ShippingLabel>> getLabel(@PathVariable String labelNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                labelService.getByLabelNumber(labelNumber), "Shipping label retrieved"));
    }

    @PostMapping("/{labelNumber}/print-confirm")
    public ResponseEntity<ApiResponse<ShippingLabel>> confirmPrinted(
            @PathVariable String labelNumber,
            @RequestBody(required = false) PrintActionRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                labelService.confirmPrinted(labelNumber, request), "Label print confirmed"));
    }

    @PostMapping("/{labelNumber}/reprint")
    public ResponseEntity<ApiResponse<ShippingLabel>> reprint(
            @PathVariable String labelNumber,
            @RequestBody(required = false) PrintActionRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                labelService.requestReprint(labelNumber, request), "Label queued for reprint"));
    }

    @PostMapping("/{labelNumber}/void")
    public ResponseEntity<ApiResponse<ShippingLabel>> voidLabel(
            @PathVariable String labelNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String reason = body != null ? body.get("reason") : "Voided by operator";
        return ResponseEntity.ok(ApiResponse.ok(
                labelService.voidLabel(labelNumber, reason), "Label voided"));
    }
}