package com.wms.shipping.dispatch.controller;

import com.wms.common.api.ApiResponse;
import com.wms.shipping.dispatch.dto.PrepareShipmentDispatchRequest;
import com.wms.shipping.dispatch.dto.ReleaseAndDispatchRequest;
import com.wms.shipping.dispatch.model.ShipmentDispatch;
import com.wms.shipping.dispatch.service.ShipmentReleaseService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/shipping/dispatches")
@RequiredArgsConstructor
public class ShipmentReleaseController {

    private final ShipmentReleaseService releaseService;

    @PostMapping("/prepare")
    public ResponseEntity<ApiResponse<ShipmentDispatch>> prepareAndValidate(
            @Valid @RequestBody PrepareShipmentDispatchRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                releaseService.prepareAndValidateDispatch(request),
                "Shipment dispatch manifest prepared and validated"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<ShipmentDispatch>>> list(@RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(
                releaseService.listDispatches(status), "Shipment dispatches retrieved"));
    }

    @GetMapping("/{shipmentNumber}")
    public ResponseEntity<ApiResponse<ShipmentDispatch>> getByNumber(@PathVariable String shipmentNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                releaseService.getByShipmentNumber(shipmentNumber), "Shipment dispatch retrieved"));
    }

    @PostMapping("/{shipmentNumber}/release")
    public ResponseEntity<ApiResponse<ShipmentDispatch>> releaseAndDispatch(
            @PathVariable String shipmentNumber,
            @Valid @RequestBody ReleaseAndDispatchRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                releaseService.releaseAndDispatch(shipmentNumber, request),
                "Shipment officially released and dispatched"));
    }

    @PostMapping("/{shipmentNumber}/hold")
    public ResponseEntity<ApiResponse<ShipmentDispatch>> hold(
            @PathVariable String shipmentNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String reason = body != null ? body.get("reason") : "Placed on hold";
        return ResponseEntity.ok(ApiResponse.ok(
                releaseService.placeOnHold(shipmentNumber, reason), "Shipment dispatch placed on hold"));
    }
}