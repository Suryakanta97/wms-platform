package com.wms.shipping.printer.controller;

import com.wms.common.api.ApiResponse;
import com.wms.shipping.printer.dto.AgentAcknowledgeJobRequest;
import com.wms.shipping.printer.dto.MapWorkstationDeviceRequest;
import com.wms.shipping.printer.dto.RegisterPrinterDeviceRequest;
import com.wms.shipping.printer.dto.SubmitRawPrintJobRequest;
import com.wms.shipping.printer.model.PrintSpoolJob;
import com.wms.shipping.printer.model.PrinterDevice;
import com.wms.shipping.printer.model.WorkstationDeviceRoute;
import com.wms.shipping.printer.service.PrinterSpoolerService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/shipping/printers")
@RequiredArgsConstructor
public class PrinterDeviceController {

    private final PrinterSpoolerService spoolerService;

    // --- Hardware Device Registry & Telemetry ---
    @PostMapping("/devices")
    public ResponseEntity<ApiResponse<PrinterDevice>> registerDevice(
            @Valid @RequestBody RegisterPrinterDeviceRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                spoolerService.registerPrinterDevice(request), "Printer hardware device registered"));
    }

    @GetMapping("/devices")
    public ResponseEntity<ApiResponse<List<PrinterDevice>>> listDevices(
            @RequestParam(required = false) String operationalStatus) {
        return ResponseEntity.ok(ApiResponse.ok(
                spoolerService.listPrinters(operationalStatus), "Printer hardware devices retrieved"));
    }

    @GetMapping("/devices/{printerCode}")
    public ResponseEntity<ApiResponse<PrinterDevice>> getDevice(@PathVariable String printerCode) {
        return ResponseEntity.ok(ApiResponse.ok(
                spoolerService.getPrinterByCode(printerCode), "Printer hardware device retrieved"));
    }

    @PostMapping("/devices/{printerCode}/heartbeat")
    public ResponseEntity<ApiResponse<PrinterDevice>> heartbeat(
            @PathVariable String printerCode,
            @RequestBody Map<String, String> body) {
        String status = body.getOrDefault("operationalStatus", "ONLINE");
        String firmware = body.get("firmwareVersion");
        String errorMsg = body.get("errorMessage");
        return ResponseEntity.ok(ApiResponse.ok(
                spoolerService.updatePrinterStatusAndHeartbeat(printerCode, status, firmware, errorMsg),
                "Printer telemetry & status updated"));
    }

    // --- Workstation-to-Printer Routing ---
    @PostMapping("/routes")
    public ResponseEntity<ApiResponse<WorkstationDeviceRoute>> mapWorkstationRoute(
            @Valid @RequestBody MapWorkstationDeviceRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                spoolerService.saveWorkstationRoute(request), "Workstation printer route saved"));
    }

    @GetMapping("/routes")
    public ResponseEntity<ApiResponse<List<WorkstationDeviceRoute>>> listRoutes() {
        return ResponseEntity.ok(ApiResponse.ok(
                spoolerService.listWorkstationRoutes(), "Workstation printer routes retrieved"));
    }

    // --- Print Spooler & Edge Agent Endpoints ---
    @PostMapping("/jobs")
    public ResponseEntity<ApiResponse<PrintSpoolJob>> submitPrintJob(
            @Valid @RequestBody SubmitRawPrintJobRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                spoolerService.submitAndDispatchPrintJob(request), "Print spool job processed"));
    }

    @GetMapping("/jobs")
    public ResponseEntity<ApiResponse<List<PrintSpoolJob>>> listJobs(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String printerCode) {
        return ResponseEntity.ok(ApiResponse.ok(
                spoolerService.listJobs(status, printerCode), "Print spool jobs retrieved"));
    }

    @GetMapping("/jobs/{jobNumber}")
    public ResponseEntity<ApiResponse<PrintSpoolJob>> getJob(@PathVariable String jobNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                spoolerService.getJobByNumber(jobNumber), "Print spool job retrieved"));
    }

    @PostMapping("/jobs/{jobNumber}/retry")
    public ResponseEntity<ApiResponse<PrintSpoolJob>> retryJob(
            @PathVariable String jobNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String overridePrinter = body != null ? body.get("overridePrinterCode") : null;
        return ResponseEntity.ok(ApiResponse.ok(
                spoolerService.retryJob(jobNumber, overridePrinter), "Print spool job retried"));
    }

    @PostMapping("/jobs/{jobNumber}/cancel")
    public ResponseEntity<ApiResponse<PrintSpoolJob>> cancelJob(@PathVariable String jobNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                spoolerService.cancelJob(jobNumber), "Print spool job cancelled"));
    }

    @GetMapping("/devices/{printerCode}/poll-jobs")
    public ResponseEntity<ApiResponse<List<PrintSpoolJob>>> pollAgentJobs(
            @PathVariable String printerCode,
            @RequestParam(required = false) String agentId) {
        return ResponseEntity.ok(ApiResponse.ok(
                spoolerService.pollAgentJobs(printerCode, agentId), "Queued edge-agent print jobs retrieved"));
    }

    @PostMapping("/jobs/{jobNumber}/ack")
    public ResponseEntity<ApiResponse<PrintSpoolJob>> acknowledgeAgentJob(
            @PathVariable String jobNumber,
            @Valid @RequestBody AgentAcknowledgeJobRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                spoolerService.acknowledgeAgentJob(jobNumber, request), "Edge-agent print acknowledgment recorded"));
    }
}