package com.wms.analytics.billing.controller;

import com.wms.analytics.billing.dto.GenerateInvoiceRequest;
import com.wms.analytics.billing.dto.RecordVasChargeRequest;
import com.wms.analytics.billing.dto.RunStorageAccrualRequest;
import com.wms.analytics.billing.model.BillingInvoice;
import com.wms.analytics.billing.model.BillingRateCard;
import com.wms.analytics.billing.model.ChargeableActivityRecord;
import com.wms.analytics.billing.service.ThreePlBillingService;
import com.wms.common.api.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/analytics/billing")
@RequiredArgsConstructor
public class ThreePlBillingController {

    private final ThreePlBillingService billingService;

    // --- Rate Cards ---
    @PostMapping("/rate-cards")
    public ResponseEntity<ApiResponse<BillingRateCard>> createRateCard(
            @Valid @RequestBody BillingRateCard rateCard) {
        return ResponseEntity.ok(ApiResponse.ok(
                billingService.createRateCard(rateCard), "3PL billing rate card created"));
    }

    @GetMapping("/rate-cards")
    public ResponseEntity<ApiResponse<List<BillingRateCard>>> listRateCards(
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(
                billingService.listRateCards(status), "3PL billing rate cards retrieved"));
    }

    // --- Metered Activities, VAS Charges & Daily Storage Accruals ---
    @GetMapping("/activities")
    public ResponseEntity<ApiResponse<List<ChargeableActivityRecord>>> listActivities(
            @RequestParam(required = false) String billingStatus,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate) {
        return ResponseEntity.ok(ApiResponse.ok(
                billingService.listActivities(billingStatus, fromDate, toDate),
                "Chargeable warehouse activities retrieved"));
    }

    @PostMapping("/vas-charges")
    public ResponseEntity<ApiResponse<ChargeableActivityRecord>> recordVasCharge(
            @Valid @RequestBody RecordVasChargeRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                billingService.recordVasCharge(request), "Value-Added Service (VAS) charge recorded"));
    }

    @PostMapping("/storage-accruals/run")
    public ResponseEntity<ApiResponse<ChargeableActivityRecord>> runStorageAccrual(
            @RequestBody(required = false) RunStorageAccrualRequest request) {
        RunStorageAccrualRequest effective = request != null ? request : new RunStorageAccrualRequest();
        return ResponseEntity.ok(ApiResponse.ok(
                billingService.runDailyStorageAccrual(effective), "Daily storage rent accrual recorded"));
    }

    // --- Period-End 3PL Invoicing ---
    @PostMapping("/invoices/generate")
    public ResponseEntity<ApiResponse<BillingInvoice>> generateInvoice(
            @Valid @RequestBody GenerateInvoiceRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                billingService.generatePeriodInvoice(request), "3PL period invoice generated"));
    }

    @GetMapping("/invoices")
    public ResponseEntity<ApiResponse<List<BillingInvoice>>> listInvoices(
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(
                billingService.listInvoices(status), "3PL billing invoices retrieved"));
    }

    @GetMapping("/invoices/{invoiceNumber}")
    public ResponseEntity<ApiResponse<BillingInvoice>> getInvoice(@PathVariable String invoiceNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                billingService.getByInvoiceNumber(invoiceNumber), "3PL billing invoice retrieved"));
    }

    @PostMapping("/invoices/{invoiceNumber}/issue")
    public ResponseEntity<ApiResponse<BillingInvoice>> issueInvoice(
            @PathVariable String invoiceNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String controllerId = body != null ? body.getOrDefault("controllerId", "FIN_CONTROLLER") : "FIN_CONTROLLER";
        return ResponseEntity.ok(ApiResponse.ok(
                billingService.approveAndIssueInvoice(invoiceNumber, controllerId),
                "3PL invoice approved and issued"));
    }

    @PostMapping("/invoices/{invoiceNumber}/pay")
    public ResponseEntity<ApiResponse<BillingInvoice>> markPaid(
            @PathVariable String invoiceNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String paymentRef = body != null ? body.get("paymentReference") : null;
        return ResponseEntity.ok(ApiResponse.ok(
                billingService.markInvoicePaid(invoiceNumber, paymentRef), "3PL invoice marked PAID"));
    }

    @PostMapping("/invoices/{invoiceNumber}/void")
    public ResponseEntity<ApiResponse<BillingInvoice>> voidInvoice(
            @PathVariable String invoiceNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String reason = body != null ? body.get("reason") : "Voided";
        return ResponseEntity.ok(ApiResponse.ok(
                billingService.voidInvoice(invoiceNumber, reason), "3PL invoice voided"));
    }
}