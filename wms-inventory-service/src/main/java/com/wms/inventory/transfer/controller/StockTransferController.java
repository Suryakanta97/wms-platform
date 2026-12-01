package com.wms.inventory.transfer.controller;

import com.wms.common.api.ApiResponse;
import com.wms.inventory.transfer.dto.CreateStockTransferRequest;
import com.wms.inventory.transfer.dto.DispatchTransferRequest;
import com.wms.inventory.transfer.dto.ReceiveOrCompleteTransferRequest;
import com.wms.inventory.transfer.model.StockTransferOrder;
import com.wms.inventory.transfer.service.StockTransferService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/inventory/transfers")
@RequiredArgsConstructor
public class StockTransferController {

    private final StockTransferService transferService;

    @PostMapping
    public ResponseEntity<ApiResponse<StockTransferOrder>> create(
            @Valid @RequestBody CreateStockTransferRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                transferService.createTransfer(request), "Stock transfer order processed"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<StockTransferOrder>>> list(
            @RequestParam(defaultValue = "OUTGOING") String direction,
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(
                transferService.listTransfers(direction, status), "Stock transfers retrieved"));
    }

    @GetMapping("/{transferNumber}")
    public ResponseEntity<ApiResponse<StockTransferOrder>> getByNumber(@PathVariable String transferNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                transferService.getByTransferNumber(transferNumber), "Stock transfer retrieved"));
    }

    @PostMapping("/{transferNumber}/dispatch")
    public ResponseEntity<ApiResponse<StockTransferOrder>> dispatch(
            @PathVariable String transferNumber,
            @Valid @RequestBody DispatchTransferRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                transferService.dispatchTransfer(transferNumber, request),
                "Inter-warehouse stock transfer dispatched into IN_TRANSIT"));
    }

    @PostMapping("/{transferNumber}/complete")
    public ResponseEntity<ApiResponse<StockTransferOrder>> completeOrReceive(
            @PathVariable String transferNumber,
            @Valid @RequestBody ReceiveOrCompleteTransferRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                transferService.completeOrReceiveTransfer(transferNumber, request),
                "Stock transfer completed and inventory balances updated"));
    }

    @PostMapping("/{transferNumber}/cancel")
    public ResponseEntity<ApiResponse<StockTransferOrder>> cancel(
            @PathVariable String transferNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String reason = body != null ? body.get("reason") : "Cancelled";
        return ResponseEntity.ok(ApiResponse.ok(
                transferService.cancelTransfer(transferNumber, reason), "Stock transfer cancelled"));
    }
}