package com.wms.tenant.portal.controller;

import com.wms.common.api.ApiResponse;
import com.wms.tenant.portal.dto.ClientPortalSummaryDto;
import com.wms.tenant.portal.service.ThreePlClientPortalService;
import com.wms.tenant.portal.service.ThreePlClientPortalService.PortalRow;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/tenants/portal")
@RequiredArgsConstructor
public class ThreePlClientPortalController {

    private final ThreePlClientPortalService portalService;

    @GetMapping("/summary")
    public ResponseEntity<ApiResponse<ClientPortalSummaryDto>> getPortalSummary(
            @RequestParam(required = false) String ownerCustomerCode,
            @RequestHeader(name = "X-Owner-Customer-Code", required = false) String headerOwner) {
        String effectiveOwner = resolveOwner(ownerCustomerCode, headerOwner);
        return ResponseEntity.ok(ApiResponse.ok(
                portalService.getClientPortalSummary(effectiveOwner),
                "3PL client self-service portal summary retrieved"));
    }

    @GetMapping("/inventory")
    public ResponseEntity<ApiResponse<List<PortalRow>>> getPortalInventory(
            @RequestParam(required = false) String ownerCustomerCode,
            @RequestParam(required = false) String skuCode,
            @RequestHeader(name = "X-Owner-Customer-Code", required = false) String headerOwner) {
        String effectiveOwner = resolveOwner(ownerCustomerCode, headerOwner);
        return ResponseEntity.ok(ApiResponse.ok(
                portalService.getScopedInventory(effectiveOwner, skuCode),
                "3PL client inventory visibility retrieved"));
    }

    @GetMapping("/orders")
    public ResponseEntity<ApiResponse<List<PortalRow>>> getPortalOrders(
            @RequestParam(required = false) String ownerCustomerCode,
            @RequestParam(required = false) String status,
            @RequestHeader(name = "X-Owner-Customer-Code", required = false) String headerOwner) {
        String effectiveOwner = resolveOwner(ownerCustomerCode, headerOwner);
        return ResponseEntity.ok(ApiResponse.ok(
                portalService.getScopedOrders(effectiveOwner, status),
                "3PL client sales orders retrieved"));
    }

    @GetMapping("/shipments")
    public ResponseEntity<ApiResponse<List<PortalRow>>> getPortalShipments(
            @RequestParam(required = false) String ownerCustomerCode,
            @RequestHeader(name = "X-Owner-Customer-Code", required = false) String headerOwner) {
        String effectiveOwner = resolveOwner(ownerCustomerCode, headerOwner);
        return ResponseEntity.ok(ApiResponse.ok(
                portalService.getScopedShipments(effectiveOwner),
                "3PL client carrier shipment tracking retrieved"));
    }

    @GetMapping("/invoices")
    public ResponseEntity<ApiResponse<List<PortalRow>>> getPortalInvoices(
            @RequestParam(required = false) String ownerCustomerCode,
            @RequestHeader(name = "X-Owner-Customer-Code", required = false) String headerOwner) {
        String effectiveOwner = resolveOwner(ownerCustomerCode, headerOwner);
        return ResponseEntity.ok(ApiResponse.ok(
                portalService.getScopedInvoices(effectiveOwner),
                "3PL client billing invoices retrieved"));
    }

    private String resolveOwner(String queryOwner, String headerOwner) {
        if (headerOwner != null && !headerOwner.isBlank()) {
            return headerOwner.trim();
        }
        return queryOwner != null ? queryOwner.trim() : null;
    }
}