package com.wms.shipping.printer.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.shipping.label.dto.PrintActionRequest;
import com.wms.shipping.label.model.ShippingLabel;
import com.wms.shipping.label.service.LabelManagementService;
import com.wms.shipping.printer.dto.AgentAcknowledgeJobRequest;
import com.wms.shipping.printer.dto.MapWorkstationDeviceRequest;
import com.wms.shipping.printer.dto.RegisterPrinterDeviceRequest;
import com.wms.shipping.printer.dto.SubmitRawPrintJobRequest;
import com.wms.shipping.printer.model.PrintSpoolJob;
import com.wms.shipping.printer.model.PrinterDevice;
import com.wms.shipping.printer.model.WorkstationDeviceRoute;
import com.wms.shipping.printer.repository.PrintSpoolJobRepository;
import com.wms.shipping.printer.repository.PrinterDeviceRepository;
import com.wms.shipping.printer.repository.WorkstationDeviceRouteRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class PrinterSpoolerService {

    private static final String OUTBOUND_SHIPPING_TOPIC = "wms.outbound.shipping";
    private static final Set<String> UNAVAILABLE_PRINTER_STATUSES =
            Set.of("OFFLINE", "PAPER_OUT", "RIBBON_OUT", "MAINTENANCE");

    private final PrinterDeviceRepository printerRepository;
    private final WorkstationDeviceRouteRepository routeRepository;
    private final PrintSpoolJobRepository jobRepository;
    private final LabelManagementService labelManagementService;
    private final OutboxPublisher outboxPublisher;

    // --- Hardware Device Registry & Telemetry ---

    @Transactional
    public PrinterDevice registerPrinterDevice(RegisterPrinterDeviceRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        String code = req.getPrinterCode().trim().toUpperCase();
        printerRepository.findByTenantIdAndWarehouseIdAndPrinterCode(tenantId, warehouseId, code)
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("Printer device already registered: " + code);
                });

        String protocol = req.getConnectionProtocol() != null
                ? req.getConnectionProtocol().trim().toUpperCase()
                : "SIMULATED_VIRTUAL";

        if ("RAW_TCP_SOCKET".equals(protocol) && (req.getIpAddress() == null || req.getIpAddress().isBlank())) {
            throw new IllegalArgumentException("ipAddress is required when connectionProtocol is RAW_TCP_SOCKET");
        }

        PrinterDevice device = new PrinterDevice();
        device.setTenantId(tenantId);
        device.setWarehouseId(warehouseId);
        device.setPrinterCode(code);
        device.setDeviceName(req.getDeviceName().trim());
        device.setDeviceCategory(req.getDeviceCategory() != null ? req.getDeviceCategory().trim().toUpperCase() : "THERMAL_LABEL_PRINTER");
        device.setManufacturer(req.getManufacturer());
        device.setModelNumber(req.getModelNumber());
        device.setSerialNumber(req.getSerialNumber());
        device.setFirmwareVersion(req.getFirmwareVersion());
        device.setZoneCode(req.getZoneCode());
        device.setStationCode(req.getStationCode());
        device.setOwnerCustomerCode(req.getOwnerCustomerCode());
        device.setConnectionProtocol(protocol);
        device.setIpAddress(req.getIpAddress());
        device.setTcpPort(req.getTcpPort() != null ? req.getTcpPort() : 9100);
        device.setSocketTimeoutMs(req.getSocketTimeoutMs() != null ? req.getSocketTimeoutMs() : 3000);
        device.setEdgeAgentId(req.getEdgeAgentId());
        device.setSupportedLanguage(req.getSupportedLanguage() != null ? req.getSupportedLanguage().trim().toUpperCase() : "ZPL");
        device.setDpi(req.getDpi() != null ? req.getDpi() : 203);
        device.setLabelWidthInches(req.getLabelWidthInches() != null ? req.getLabelWidthInches() : 4.0);
        device.setLabelHeightInches(req.getLabelHeightInches() != null ? req.getLabelHeightInches() : 6.0);
        device.setSupportedLabelTypes(req.getSupportedLabelTypes() != null ? req.getSupportedLabelTypes() : List.of());
        device.setFailoverPrinterCode(req.getFailoverPrinterCode() != null ? req.getFailoverPrinterCode().trim().toUpperCase() : null);
        device.setOperationalStatus("ONLINE");
        device.setLastHeartbeatAt(Instant.now());
        device.setTotalJobsPrinted(0L);
        device.setActive(true);
        device.setCustomAttributes(req.getCustomAttributes());

        return printerRepository.save(device);
    }

    @Transactional
    public PrinterDevice updatePrinterStatusAndHeartbeat(
            String printerCode, String operationalStatus, String firmwareVersion, String errorMessage) {

        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        PrinterDevice printer = getPrinterByCode(printerCode);
        String normalizedStatus = operationalStatus != null
                ? operationalStatus.trim().toUpperCase()
                : printer.getOperationalStatus();

        printer.setOperationalStatus(normalizedStatus);
        printer.setLastHeartbeatAt(Instant.now());
        if (firmwareVersion != null && !firmwareVersion.isBlank()) {
            printer.setFirmwareVersion(firmwareVersion.trim());
        }
        printer.setLastErrorMessage(errorMessage);

        PrinterDevice saved = printerRepository.save(printer);

        if (UNAVAILABLE_PRINTER_STATUSES.contains(normalizedStatus)) {
            outboxPublisher.recordEvent(
                    tenantId,
                    "PrinterDevice",
                    saved.getId(),
                    "PRINTER_HARDWARE_ALERT",
                    OUTBOUND_SHIPPING_TOPIC,
                    Map.ofEntries(
                            Map.entry("tenantId", tenantId),
                            Map.entry("warehouseId", warehouseId),
                            Map.entry("printerCode", saved.getPrinterCode()),
                            Map.entry("stationCode", safeStr(saved.getStationCode(), "UNASSIGNED")),
                            Map.entry("operationalStatus", normalizedStatus),
                            Map.entry("failoverPrinterCode", safeStr(saved.getFailoverPrinterCode(), "NONE")),
                            Map.entry("errorMessage", safeStr(errorMessage, "Printer reported offline/media fault"))
                    )
            );
        }
        return saved;
    }

    // --- Workstation Device Mapping ---

    @Transactional
    public WorkstationDeviceRoute saveWorkstationRoute(MapWorkstationDeviceRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        String station = req.getStationCode().trim().toUpperCase();
        String labelType = req.getLabelType().trim().toUpperCase();
        String primaryCode = req.getPrimaryPrinterCode().trim().toUpperCase();

        // Validate primary printer exists
        getPrinterByCode(primaryCode);
        String backupCode = null;
        if (req.getBackupPrinterCode() != null && !req.getBackupPrinterCode().isBlank()) {
            backupCode = req.getBackupPrinterCode().trim().toUpperCase();
            getPrinterByCode(backupCode);
        }

        WorkstationDeviceRoute route = routeRepository
                .findByTenantIdAndWarehouseIdAndStationCodeAndLabelType(tenantId, warehouseId, station, labelType)
                .orElseGet(() -> {
                    WorkstationDeviceRoute r = new WorkstationDeviceRoute();
                    r.setTenantId(tenantId);
                    r.setWarehouseId(warehouseId);
                    r.setStationCode(station);
                    r.setLabelType(labelType);
                    return r;
                });

        route.setPrimaryPrinterCode(primaryCode);
        route.setBackupPrinterCode(backupCode);
        route.setDefaultCopies(req.getDefaultCopies() != null && req.getDefaultCopies() > 0 ? req.getDefaultCopies() : 1);
        route.setActive(true);
        route.setCustomAttributes(req.getCustomAttributes());

        return routeRepository.save(route);
    }

    // --- Print Spooler & Hardware Dispatch ---

    @Transactional
    public PrintSpoolJob submitAndDispatchPrintJob(SubmitRawPrintJobRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        String rawPayload = req.getRawPrintPayload();
        String labelType = (req.getLabelType() != null && !req.getLabelType().isBlank())
                ? req.getLabelType().trim().toUpperCase()
                : "SHIPPING_LABEL";
        String orderNumber = req.getOrderNumber();
        String targetLpn = req.getTargetLpn();
        String formatLang = (req.getFormatLanguage() != null && !req.getFormatLanguage().isBlank())
                ? req.getFormatLanguage().trim().toUpperCase()
                : "ZPL";

        // If labelNumber is provided, resolve the rendered ZPL payload from Module 19
        if (req.getLabelNumber() != null && !req.getLabelNumber().isBlank()) {
            ShippingLabel label = labelManagementService.getByLabelNumber(req.getLabelNumber().trim());
            if (rawPayload == null || rawPayload.isBlank()) {
                rawPayload = label.getRenderedPayload();
            }
            labelType = label.getLabelType();
            if (orderNumber == null || orderNumber.isBlank()) orderNumber = label.getOrderNumber();
            if (targetLpn == null || targetLpn.isBlank()) targetLpn = label.getTargetLpn();
            if (label.getFormatLanguage() != null) formatLang = label.getFormatLanguage();
        }

        if (rawPayload == null || rawPayload.isBlank()) {
            throw new IllegalArgumentException("Either rawPrintPayload or a valid labelNumber is required");
        }

        ResolvedPrinterTarget resolvedTarget = resolveTargetPrinter(
                tenantId, warehouseId, req.getTargetPrinterCode(), req.getSourceStationCode(), labelType);

        int copies = (req.getCopies() != null && req.getCopies() > 0) ? req.getCopies() : 1;
        String finalBuffer = buildMultiCopyPayload(rawPayload, formatLang, copies);

        PrintSpoolJob job = new PrintSpoolJob();
        job.setTenantId(tenantId);
        job.setWarehouseId(warehouseId);
        job.setJobNumber("PRT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        job.setLabelNumber(req.getLabelNumber());
        job.setLabelType(labelType);
        job.setOrderNumber(orderNumber);
        job.setTargetLpn(targetLpn);
        job.setSourceStationCode(req.getSourceStationCode());
        job.setRequestedPrinterCode(req.getTargetPrinterCode());
        job.setAssignedPrinterCode(resolvedTarget.printer().getPrinterCode());
        job.setFailoverTriggered(resolvedTarget.failoverTriggered());
        job.setFailoverReason(resolvedTarget.failoverReason());
        job.setDispatchProtocol(resolvedTarget.printer().getConnectionProtocol());
        job.setFormatLanguage(formatLang);
        job.setCopies(copies);
        job.setRawPrintPayload(finalBuffer);
        job.setAttemptCount(0);
        job.setMaxRetries(3);
        job.setTriggeredByOperatorId(req.getOperatorId() != null ? req.getOperatorId() : "SPOOLER_ENGINE");
        job.setQueuedAt(Instant.now());
        job.setStatus("QUEUED");
        job.setMetadata(req.getMetadata());

        PrintSpoolJob savedJob = jobRepository.save(job);
        return executeSpoolDispatch(tenantId, warehouseId, savedJob, resolvedTarget.printer());
    }

    /**
     * Polled by an on-premise Edge Print-Bridge Agent for printers configured with EDGE_AGENT_PULL.
     */
    @Transactional
    public List<PrintSpoolJob> pollAgentJobs(String printerCode, String agentId) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        PrinterDevice printer = getPrinterByCode(printerCode);
        printer.setLastHeartbeatAt(Instant.now());
        if (agentId != null && !agentId.isBlank()) {
            printer.setEdgeAgentId(agentId.trim());
        }
        printerRepository.save(printer);

        List<PrintSpoolJob> pendingJobs = jobRepository
                .findByTenantIdAndWarehouseIdAndAssignedPrinterCodeAndStatusOrderByQueuedAtAsc(
                        tenantId, warehouseId, printer.getPrinterCode(), "QUEUED_FOR_AGENT");

        Instant now = Instant.now();
        for (PrintSpoolJob job : pendingJobs) {
            job.setAttemptCount(job.getAttemptCount() + 1);
            job.setDispatchedAt(now);
            job.setStatus("DISPATCHING");
        }
        return jobRepository.saveAll(pendingJobs);
    }

    /**
     * Callback invoked by the Edge Print-Bridge Agent after transmitting ZPL bytes over local USB/LAN.
     */
    @Transactional
    public PrintSpoolJob acknowledgeAgentJob(String jobNumber, AgentAcknowledgeJobRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        PrintSpoolJob job = getJobByNumber(jobNumber);
        PrinterDevice printer = getPrinterByCode(job.getAssignedPrinterCode());
        Instant now = Instant.now();

        if (req.isSuccess()) {
            job.setStatus("COMPLETED");
            job.setCompletedAt(now);
            job.setFailureReason(null);

            printer.setTotalJobsPrinted((printer.getTotalJobsPrinted() != null ? printer.getTotalJobsPrinted() : 0L) + 1L);
            printer.setLastPrintedAt(now);
            printer.setLastHeartbeatAt(now);
            printerRepository.save(printer);

            syncLabelPrintedIfLinked(job, req.getAgentId());
            emitPrintCompletedEvent(tenantId, warehouseId, job);
        } else {
            job.setStatus("FAILED");
            job.setFailureReason(req.getErrorMessage() != null ? req.getErrorMessage() : "Edge agent reported print failure");
            emitPrintFailedEvent(tenantId, warehouseId, job);
        }

        return jobRepository.save(job);
    }

    /**
     * Retries a FAILED print job (optionally redirecting to an alternate healthy printer).
     */
    @Transactional
    public PrintSpoolJob retryJob(String jobNumber, String overridePrinterCode) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        PrintSpoolJob job = getJobByNumber(jobNumber);
        if ("COMPLETED".equals(job.getStatus()) || "CANCELLED".equals(job.getStatus())) {
            throw new IllegalStateException("Cannot retry print job in status: " + job.getStatus());
        }

        PrinterDevice printer;
        if (overridePrinterCode != null && !overridePrinterCode.isBlank()) {
            printer = getPrinterByCode(overridePrinterCode.trim().toUpperCase());
            job.setAssignedPrinterCode(printer.getPrinterCode());
            job.setDispatchProtocol(printer.getConnectionProtocol());
        } else {
            printer = getPrinterByCode(job.getAssignedPrinterCode());
        }

        job.setFailureReason(null);
        job.setStatus("QUEUED");
        return executeSpoolDispatch(tenantId, warehouseId, job, printer);
    }

    @Transactional
    public PrintSpoolJob cancelJob(String jobNumber) {
        PrintSpoolJob job = getJobByNumber(jobNumber);
        if ("COMPLETED".equals(job.getStatus())) {
            throw new IllegalStateException("Cannot cancel an already COMPLETED print job");
        }
        job.setStatus("CANCELLED");
        return jobRepository.save(job);
    }

    public PrinterDevice getPrinterByCode(String printerCode) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return printerRepository.findByTenantIdAndWarehouseIdAndPrinterCode(
                        tenantId, warehouseId, printerCode.trim().toUpperCase())
                .orElseThrow(() -> new IllegalArgumentException("Printer device not found: " + printerCode));
    }

    public List<PrinterDevice> listPrinters(String operationalStatus) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (operationalStatus != null && !operationalStatus.isBlank()) {
            return printerRepository.findByTenantIdAndWarehouseIdAndOperationalStatus(
                    tenantId, warehouseId, operationalStatus.trim().toUpperCase());
        }
        return printerRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    public List<WorkstationDeviceRoute> listWorkstationRoutes() {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return routeRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    public PrintSpoolJob getJobByNumber(String jobNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return jobRepository.findByTenantIdAndWarehouseIdAndJobNumber(tenantId, warehouseId, jobNumber)
                .orElseThrow(() -> new IllegalArgumentException("Print spool job not found: " + jobNumber));
    }

    public List<PrintSpoolJob> listJobs(String status, String printerCode) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (printerCode != null && !printerCode.isBlank() && status != null && !status.isBlank()) {
            return jobRepository.findByTenantIdAndWarehouseIdAndAssignedPrinterCodeAndStatusOrderByQueuedAtAsc(
                    tenantId, warehouseId, printerCode.trim().toUpperCase(), status.trim().toUpperCase());
        }
        if (status != null && !status.isBlank()) {
            return jobRepository.findByTenantIdAndWarehouseIdAndStatus(tenantId, warehouseId, status.trim().toUpperCase());
        }
        return jobRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    // --- Internal Dispatch & Routing Engine ---

    private PrintSpoolJob executeSpoolDispatch(
            String tenantId, String warehouseId, PrintSpoolJob job, PrinterDevice printer) {

        Instant now = Instant.now();
        String protocol = printer.getConnectionProtocol() != null
                ? printer.getConnectionProtocol().trim().toUpperCase()
                : "SIMULATED_VIRTUAL";

        if ("EDGE_AGENT_PULL".equals(protocol)) {
            job.setStatus("QUEUED_FOR_AGENT");
            return jobRepository.save(job);
        }

        job.setAttemptCount(job.getAttemptCount() + 1);
        job.setDispatchedAt(now);

        if ("SIMULATED_VIRTUAL".equals(protocol)) {
            job.setStatus("COMPLETED");
            job.setCompletedAt(now);
            PrintSpoolJob saved = jobRepository.save(job);

            printer.setTotalJobsPrinted((printer.getTotalJobsPrinted() != null ? printer.getTotalJobsPrinted() : 0L) + 1L);
            printer.setLastPrintedAt(now);
            printerRepository.save(printer);

            syncLabelPrintedIfLinked(saved, saved.getTriggeredByOperatorId());
            emitPrintCompletedEvent(tenantId, warehouseId, saved);
            return saved;
        }

        // RAW_TCP_SOCKET (Direct Port 9100 Thermal ZPL/EPL Transmission)
        try {
            int port = printer.getTcpPort() != null ? printer.getTcpPort() : 9100;
            int timeoutMs = printer.getSocketTimeoutMs() != null ? printer.getSocketTimeoutMs() : 3000;
            sendBytesOverRawTcp(printer.getIpAddress(), port, timeoutMs, job.getRawPrintPayload());

            job.setStatus("COMPLETED");
            job.setCompletedAt(now);
            job.setFailureReason(null);
            PrintSpoolJob saved = jobRepository.save(job);

            printer.setTotalJobsPrinted((printer.getTotalJobsPrinted() != null ? printer.getTotalJobsPrinted() : 0L) + 1L);
            printer.setLastPrintedAt(now);
            printer.setLastHeartbeatAt(now);
            printerRepository.save(printer);

            syncLabelPrintedIfLinked(saved, saved.getTriggeredByOperatorId());
            emitPrintCompletedEvent(tenantId, warehouseId, saved);
            return saved;

        } catch (Exception ex) {
            log.warn("Raw TCP print dispatch failed for job={} printer={} ({}:{}): {}",
                    job.getJobNumber(), printer.getPrinterCode(), printer.getIpAddress(),
                    printer.getTcpPort(), ex.getMessage());

            job.setStatus("FAILED");
            job.setFailureReason("TCP Socket error (" + printer.getIpAddress() + ":" + printer.getTcpPort() + "): " + ex.getMessage());
            PrintSpoolJob failed = jobRepository.save(job);
            emitPrintFailedEvent(tenantId, warehouseId, failed);
            return failed;
        }
    }

    private void sendBytesOverRawTcp(String ipAddress, int port, int timeoutMs, String rawPayload) throws Exception {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(ipAddress.trim(), port), timeoutMs);
            socket.setSoTimeout(timeoutMs);
            OutputStream out = socket.getOutputStream();
            out.write(rawPayload.getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
    }

    private ResolvedPrinterTarget resolveTargetPrinter(
            String tenantId,
            String warehouseId,
            String explicitPrinterCode,
            String sourceStationCode,
            String labelType) {

        PrinterDevice primary = null;
        String routeBackupCode = null;

        // 1. Check workstation mapping if sourceStationCode is provided
        if (sourceStationCode != null && !sourceStationCode.isBlank()) {
            String station = sourceStationCode.trim().toUpperCase();
            Optional<WorkstationDeviceRoute> routeOpt = routeRepository
                    .findByTenantIdAndWarehouseIdAndStationCodeAndLabelType(tenantId, warehouseId, station, labelType)
                    .or(() -> routeRepository.findByTenantIdAndWarehouseIdAndStationCodeAndLabelType(
                            tenantId, warehouseId, station, "ALL"));

            if (routeOpt.isPresent() && routeOpt.get().isActive()) {
                routeBackupCode = routeOpt.get().getBackupPrinterCode();
                if (explicitPrinterCode == null || explicitPrinterCode.isBlank()) {
                    primary = printerRepository.findByTenantIdAndWarehouseIdAndPrinterCode(
                            tenantId, warehouseId, routeOpt.get().getPrimaryPrinterCode()).orElse(null);
                }
            }
        }

        // 2. Explicit printer code takes priority when specified
        if (explicitPrinterCode != null && !explicitPrinterCode.isBlank()) {
            primary = printerRepository.findByTenantIdAndWarehouseIdAndPrinterCode(
                    tenantId, warehouseId, explicitPrinterCode.trim().toUpperCase()).orElse(null);
        }

        // 3. Fallback to first active printer in warehouse if neither station route nor explicit code matched
        if (primary == null) {
            primary = printerRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId).stream()
                    .filter(PrinterDevice::isActive)
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException(
                            "No printer devices registered in warehouse " + warehouseId));
        }

        // 4. Automatic Failover if primary printer is OFFLINE / PAPER_OUT / RIBBON_OUT
        if (UNAVAILABLE_PRINTER_STATUSES.contains(primary.getOperationalStatus())) {
            String failoverCode = (primary.getFailoverPrinterCode() != null && !primary.getFailoverPrinterCode().isBlank())
                    ? primary.getFailoverPrinterCode()
                    : routeBackupCode;

            if (failoverCode != null && !failoverCode.isBlank()) {
                Optional<PrinterDevice> backupOpt = printerRepository
                        .findByTenantIdAndWarehouseIdAndPrinterCode(tenantId, warehouseId, failoverCode);
                if (backupOpt.isPresent() && backupOpt.get().isActive()
                        && !UNAVAILABLE_PRINTER_STATUSES.contains(backupOpt.get().getOperationalStatus())) {
                    return new ResolvedPrinterTarget(
                            backupOpt.get(),
                            true,
                            "Primary printer " + primary.getPrinterCode() + " was " + primary.getOperationalStatus()
                    );
                }
            }
        }

        return new ResolvedPrinterTarget(primary, false, null);
    }

    private String buildMultiCopyPayload(String rawPayload, String formatLang, int copies) {
        if (copies <= 1) {
            return rawPayload;
        }
        if ("ZPL".equalsIgnoreCase(formatLang) && rawPayload.contains("^XZ")) {
            // Inject ZPL ^PQ (Print Quantity) right before ^XZ
            return rawPayload.replace("^XZ", "^PQ" + copies + ",0,1,Y\n^XZ");
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < copies; i++) {
            sb.append(rawPayload).append("\n");
        }
        return sb.toString();
    }

    private void syncLabelPrintedIfLinked(PrintSpoolJob job, String operatorId) {
        if (job.getLabelNumber() == null || job.getLabelNumber().isBlank()) {
            return;
        }
        try {
            PrintActionRequest ack = new PrintActionRequest();
            ack.setOperatorId(operatorId != null ? operatorId : "PRINTER_SPOOLER");
            ack.setTargetPrinterId(job.getAssignedPrinterCode());
            labelManagementService.confirmPrinted(job.getLabelNumber(), ack);
        } catch (Exception ex) {
            log.warn("Unable to sync print confirmation back to label {}: {}", job.getLabelNumber(), ex.getMessage());
        }
    }

    private void emitPrintCompletedEvent(String tenantId, String warehouseId, PrintSpoolJob job) {
        outboxPublisher.recordEvent(
                tenantId,
                "PrintSpoolJob",
                job.getId(),
                "PRINT_JOB_COMPLETED",
                OUTBOUND_SHIPPING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("jobNumber", job.getJobNumber()),
                        Map.entry("labelNumber", safeStr(job.getLabelNumber(), "")),
                        Map.entry("targetLpn", safeStr(job.getTargetLpn(), "")),
                        Map.entry("assignedPrinterCode", job.getAssignedPrinterCode()),
                        Map.entry("failoverTriggered", job.isFailoverTriggered()),
                        Map.entry("copies", job.getCopies())
                )
        );
    }

    private void emitPrintFailedEvent(String tenantId, String warehouseId, PrintSpoolJob job) {
        outboxPublisher.recordEvent(
                tenantId,
                "PrintSpoolJob",
                job.getId(),
                "PRINT_JOB_FAILED",
                OUTBOUND_SHIPPING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("jobNumber", job.getJobNumber()),
                        Map.entry("labelNumber", safeStr(job.getLabelNumber(), "")),
                        Map.entry("assignedPrinterCode", job.getAssignedPrinterCode()),
                        Map.entry("failureReason", safeStr(job.getFailureReason(), "Unknown printer error"))
                )
        );
    }

    private record ResolvedPrinterTarget(
            PrinterDevice printer,
            boolean failoverTriggered,
            String failoverReason
    ) {}

    private String safeStr(String val, String fallback) {
        return (val != null && !val.isBlank() && !"null".equalsIgnoreCase(val)) ? val.trim() : fallback;
    }

    private String requireWarehouseId() {
        String wh = TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) {
            throw new IllegalArgumentException("X-Warehouse-Id header is required");
        }
        return wh;
    }
}