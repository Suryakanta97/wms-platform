package com.wms.inbound.asn.controller;

import com.wms.common.api.ApiResponse;
import com.wms.inbound.asn.dto.AsnLifecycleRequest;
import com.wms.inbound.asn.model.AdvanceShippingNotice;
import com.wms.inbound.asn.service.AdvanceShippingNoticeService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/inbound/asns")
@RequiredArgsConstructor
public class AdvanceShippingNoticeController {

    private final AdvanceShippingNoticeService asnService;

    @PostMapping
    public ResponseEntity<ApiResponse<AdvanceShippingNotice>> create(
            @Valid @RequestBody AdvanceShippingNotice request) {
        return ResponseEntity.ok(ApiResponse.ok(asnService.createAsn(request), "ASN created successfully"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<AdvanceShippingNotice>>> list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String poNumber) {
        return ResponseEntity.ok(ApiResponse.ok(asnService.listAsns(status, poNumber), "ASNs retrieved"));
    }

    @GetMapping("/{asnNumber}")
    public ResponseEntity<ApiResponse<AdvanceShippingNotice>> getByNumber(@PathVariable String asnNumber) {
        return ResponseEntity.ok(ApiResponse.ok(asnService.getByAsnNumber(asnNumber), "ASN retrieved"));
    }

    @PostMapping("/{asnNumber}/in-transit")
    public ResponseEntity<ApiResponse<AdvanceShippingNotice>> markInTransit(
            @PathVariable String asnNumber,
            @RequestBody(required = false) AsnLifecycleRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(asnService.markInTransit(asnNumber, request), "ASN marked IN_TRANSIT"));
    }

    @PostMapping("/{asnNumber}/arrive")
    public ResponseEntity<ApiResponse<AdvanceShippingNotice>> markArrived(
            @PathVariable String asnNumber,
            @RequestBody(required = false) AsnLifecycleRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(asnService.markArrivedAtGate(asnNumber, request), "ASN marked ARRIVED_AT_GATE"));
    }

    @PostMapping("/{asnNumber}/cancel")
    public ResponseEntity<ApiResponse<AdvanceShippingNotice>> cancel(
            @PathVariable String asnNumber,
            @RequestBody(required = false) AsnLifecycleRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(asnService.cancelAsn(asnNumber, request), "ASN cancelled"));
    }
}