package com.wms.inbound.workflow.controller;

import com.wms.common.api.ApiResponse;
import com.wms.inbound.workflow.dto.ConvertPoToAsnRequest;
import com.wms.inbound.workflow.dto.ValidateAsnRequest;
import com.wms.inbound.workflow.service.GrnLottablePropagationService;
import com.wms.inbound.workflow.service.InboundReceiptLifecycleService;
import com.wms.inbound.workflow.service.PoToAsnWorkflowService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/inbound")
@RequiredArgsConstructor
public class PoAsnWorkflowController {

    private final PoToAsnWorkflowService workflowService;

    @PostMapping("/pos/{poNumber}/accept")
    public ResponseEntity<ApiResponse<Object>> acceptPo(
            @PathVariable String poNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String approvedBy = body != null ? body.get("approvedBy") : "INBOUND_SUPERVISOR";
        return ResponseEntity.ok(ApiResponse.ok(
                (Object) workflowService.acceptPurchaseOrder(poNumber, approvedBy),
                "Purchase Order accepted"));
    }

    @PostMapping("/pos/{poNumber}/convert-to-asn")
    public ResponseEntity<ApiResponse<Object>> convertPoToAsn(
            @PathVariable String poNumber,
            @RequestBody(required = false) ConvertPoToAsnRequest request) {
        ConvertPoToAsnRequest effective = request != null ? request : new ConvertPoToAsnRequest();
        return ResponseEntity.ok(ApiResponse.ok(
                (Object) workflowService.convertPoToAsn(poNumber, effective),
                "Purchase Order converted to Inbound ASN"));
    }

    @PostMapping("/asns/{asnNumber}/validate")
    public ResponseEntity<ApiResponse<Object>> validateAsn(
            @PathVariable String asnNumber,
            @RequestBody(required = false) ValidateAsnRequest request) {
        ValidateAsnRequest effective = request != null ? request : new ValidateAsnRequest();
        return ResponseEntity.ok(ApiResponse.ok(
                (Object) workflowService.validateAsn(asnNumber, effective),
                "Inbound ASN validated against PO and 15-Lottable rules"));
    }

    private final GrnLottablePropagationService grnPropagationService;

    @GetMapping("/asns/{asnNumber}")
    public ResponseEntity<ApiResponse<Object>> getAsn(@PathVariable String asnNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                (Object) grnPropagationService.getAsnByNumber(asnNumber),
                "Inbound ASN retrieved"));
    }

    @PostMapping("/grns/receive-from-asn")
    public ResponseEntity<ApiResponse<Object>> receiveGrnFromAsn(
            @jakarta.validation.Valid @RequestBody com.wms.inbound.workflow.dto.ReceiveGrnFromAsnRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                (Object) grnPropagationService.receiveGrnFromAsn(request),
                "GRN posted and 15-Lottable attributes propagated to inventory"));
    }

    private final InboundReceiptLifecycleService receiptLifecycleService;

    @PostMapping("/receipts/from-asn/{asnNumber}")
    public ResponseEntity<ApiResponse<Object>> createReceiptFromAsn(
            @PathVariable String asnNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String dock = body != null ? body.get("dockLocationCode") : "DOCK-IN-01";
        String op = body != null ? body.get("operatorId") : "OP_RCV_01";
        return ResponseEntity.ok(ApiResponse.ok(
                (Object) receiptLifecycleService.createReceiptFromAsn(asnNumber, dock, op),
                "Receipt & Receipt Detail created and acknowledged"));
    }

    @PatchMapping("/receipts/{receiptNumber}/lines/{lineNumber}")
    public ResponseEntity<ApiResponse<Object>> editReceiptLine(
            @PathVariable String receiptNumber,
            @PathVariable int lineNumber,
            @RequestBody Map<String, Object> body) {
        Double goodQty = body.get("receivedGoodQty") != null ? Double.parseDouble(String.valueOf(body.get("receivedGoodQty"))) : null;
        Double dmgQty = body.get("receivedDamagedQty") != null ? Double.parseDouble(String.valueOf(body.get("receivedDamagedQty"))) : null;
        String lpn = body.get("lpn") != null ? String.valueOf(body.get("lpn")) : null;
        String disp = body.get("dispositionStatus") != null ? String.valueOf(body.get("dispositionStatus")) : null;
        return ResponseEntity.ok(ApiResponse.ok(
                (Object) receiptLifecycleService.editReceiptDetailLine(receiptNumber, lineNumber, goodQty, dmgQty, lpn, disp),
                "Receipt detail line updated"));
    }

    @PostMapping("/receipts/{receiptNumber}/finalize")
    public ResponseEntity<ApiResponse<Object>> finalizeReceipt(
            @PathVariable String receiptNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String finalizedBy = body != null ? body.get("finalizedBy") : "OP_RCV_SUP";
        return ResponseEntity.ok(ApiResponse.ok(
                (Object) receiptLifecycleService.finalizeReceiptToInventory(receiptNumber, finalizedBy),
                "Receipt finalized to LOTLOCID inventory table and marked COMPLETED"));
    }
}