package com.wms.inbound.receiving.controller;

import com.wms.common.api.ApiResponse;
import com.wms.inbound.receiving.dto.ReceiveGoodsRequest;
import com.wms.inbound.receiving.model.GoodsReceipt;
import com.wms.inbound.receiving.service.ReceivingService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/inbound/receiving")
@RequiredArgsConstructor
public class ReceivingController {

    private final ReceivingService receivingService;

    @PostMapping
    public ResponseEntity<ApiResponse<GoodsReceipt>> receive(@Valid @RequestBody ReceiveGoodsRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                receivingService.receiveGoods(request), "Goods receipt posted successfully"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<GoodsReceipt>>> list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String asnNumber,
            @RequestParam(required = false) String poNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                receivingService.listGoodsReceipts(status, asnNumber, poNumber), "Goods receipts retrieved"));
    }

    @GetMapping("/{grnNumber}")
    public ResponseEntity<ApiResponse<GoodsReceipt>> getByNumber(@PathVariable String grnNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                receivingService.getByGrnNumber(grnNumber), "Goods receipt retrieved"));
    }
}