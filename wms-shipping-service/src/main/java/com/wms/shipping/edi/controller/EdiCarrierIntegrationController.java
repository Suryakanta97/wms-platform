package com.wms.shipping.edi.controller;

import com.wms.common.api.ApiResponse;
import com.wms.shipping.edi.dto.CarrierTrackingWebhookRequest;
import com.wms.shipping.edi.dto.GenerateOutboundEdiRequest;
import com.wms.shipping.edi.dto.InboundEdi940Request;
import com.wms.shipping.edi.model.CarrierShipmentTracking;
import com.wms.shipping.edi.model.EdiTransactionEnvelope;
import com.wms.shipping.edi.model.TradingPartnerCarrierProfile;
import com.wms.shipping.edi.service.EdiCarrierIntegrationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/shipping/edi")
@RequiredArgsConstructor
public class EdiCarrierIntegrationController {

    private final EdiCarrierIntegrationService ediService;

    // --- Trading Partner & Carrier Connection Profiles ---
    @PostMapping("/partners")
    public ResponseEntity<ApiResponse<TradingPartnerCarrierProfile>> savePartner(
            @Valid @RequestBody TradingPartnerCarrierProfile profile) {
        return ResponseEntity.ok(ApiResponse.ok(
                ediService.savePartnerProfile(profile), "Trading partner / carrier EDI profile saved"));
    }

    @GetMapping("/partners")
    public ResponseEntity<ApiResponse<List<TradingPartnerCarrierProfile>>> listPartners() {
        return ResponseEntity.ok(ApiResponse.ok(
                ediService.listPartnerProfiles(), "EDI trading partner profiles retrieved"));
    }

    // --- Outbound EDI 856 (ASN) & EDI 945 (Shipping Advice) ---
    @PostMapping("/outbound/shipping")
    public ResponseEntity<ApiResponse<List<EdiTransactionEnvelope>>> generateOutboundEdi(
            @Valid @RequestBody GenerateOutboundEdiRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                ediService.generateOutboundShippingEdi(request),
                "Outbound EDI 856 / 945 transaction(s) generated and transmitted"));
    }

    // --- Inbound EDI 940 (Warehouse Shipping Order) ---
    @PostMapping("/inbound/940")
    public ResponseEntity<ApiResponse<EdiTransactionEnvelope>> ingestEdi940(
            @Valid @RequestBody InboundEdi940Request request) {
        return ResponseEntity.ok(ApiResponse.ok(
                ediService.ingestInboundEdi940(request),
                "Inbound EDI 940 processed and EDI 997 functional acknowledgment issued"));
    }

    // --- EDI Interchange Audit Log & 997 Acknowledgments ---
    @GetMapping("/transactions")
    public ResponseEntity<ApiResponse<List<EdiTransactionEnvelope>>> listTransactions(
            @RequestParam(required = false) String transactionSetCode,
            @RequestParam(required = false) String referenceDocumentNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                ediService.listEdiTransactions(transactionSetCode, referenceDocumentNumber),
                "EDI transaction envelopes retrieved"));
    }

    @GetMapping("/transactions/{interchangeNumber}")
    public ResponseEntity<ApiResponse<EdiTransactionEnvelope>> getTransaction(
            @PathVariable String interchangeNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                ediService.getEdiByInterchangeNumber(interchangeNumber),
                "EDI transaction envelope retrieved"));
    }

    @PostMapping("/transactions/{interchangeNumber}/acknowledge")
    public ResponseEntity<ApiResponse<EdiTransactionEnvelope>> acknowledgeOutbound(
            @PathVariable String interchangeNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String status = body != null ? body.getOrDefault("ackStatus", "ACCEPTED") : "ACCEPTED";
        return ResponseEntity.ok(ApiResponse.ok(
                ediService.acknowledgeOutboundEdi(interchangeNumber, status),
                "Outbound EDI functional acknowledgment recorded"));
    }

    // --- Carrier Tracking & Proof-of-Delivery (POD) Webhooks ---
    @PostMapping("/carriers/webhooks/tracking")
    public ResponseEntity<ApiResponse<CarrierShipmentTracking>> carrierTrackingWebhook(
            @Valid @RequestBody CarrierTrackingWebhookRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                ediService.processCarrierTrackingWebhook(request),
                "Carrier tracking milestone & POD status updated"));
    }

    @GetMapping("/carriers/tracking")
    public ResponseEntity<ApiResponse<List<CarrierShipmentTracking>>> listTracking(
            @RequestParam(required = false) String shipmentNumber,
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(
                ediService.listTracking(shipmentNumber, status),
                "Carrier shipment tracking records retrieved"));
    }

    @GetMapping("/carriers/tracking/{trackingNumber}")
    public ResponseEntity<ApiResponse<CarrierShipmentTracking>> getTracking(
            @PathVariable String trackingNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                ediService.getTrackingByNumber(trackingNumber),
                "Carrier tracking details retrieved"));
    }
}