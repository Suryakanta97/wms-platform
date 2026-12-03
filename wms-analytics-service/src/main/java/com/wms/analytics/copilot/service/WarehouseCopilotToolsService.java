package com.wms.analytics.copilot.service;

import com.wms.common.outbox.OutboxPublisher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class WarehouseCopilotToolsService {

    public static class CopilotRow extends LinkedHashMap<String, Object> {
    }

    private final RestClient inventoryClient;
    private final RestClient putawayClient;
    private final RestClient orderClient;
    private final RestClient pickingClient;
    private final RestClient shippingClient;
    private final OutboxPublisher outboxPublisher;

    public WarehouseCopilotToolsService(
            @Value("${wms.services.inventory-url:http://localhost:8085}") String inventoryUrl,
            @Value("${wms.services.putaway-url:http://localhost:8086}") String putawayUrl,
            @Value("${wms.services.order-url:http://localhost:8087}") String orderUrl,
            @Value("${wms.services.picking-url:http://localhost:8088}") String pickingUrl,
            @Value("${wms.services.shipping-url:http://localhost:8089}") String shippingUrl,
            OutboxPublisher outboxPublisher) {
        this.inventoryClient = RestClient.builder().baseUrl(inventoryUrl).build();
        this.putawayClient = RestClient.builder().baseUrl(putawayUrl).build();
        this.orderClient = RestClient.builder().baseUrl(orderUrl).build();
        this.pickingClient = RestClient.builder().baseUrl(pickingUrl).build();
        this.shippingClient = RestClient.builder().baseUrl(shippingUrl).build();
        this.outboxPublisher = outboxPublisher;
    }

    /**
     * Tool 1: Inspect Scoped Wave Builds, Rule Check Audits, and Allocation Status.
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> inspectWaveExecution(String tenantId, String warehouseId, String waveNumber) {
        try {
            if (waveNumber != null && !waveNumber.isBlank()) {
                Map<String, Object> resp = orderClient.get()
                        .uri("/api/v1/orders/wave-orchestration/waves/{waveNo}", waveNumber.trim().toUpperCase())
                        .header("X-Tenant-Id", tenantId)
                        .header("X-Warehouse-Id", warehouseId)
                        .retrieve()
                        .body(Map.class);
                if (resp != null && resp.get("data") instanceof Map<?, ?> data) {
                    CopilotRow row = new CopilotRow();
                    data.forEach((k, v) -> row.put(String.valueOf(k), v));
                    return Map.of("found", true, "wave", row);
                }
            }

            Map<String, Object> listResp = orderClient.get()
                    .uri("/api/v1/orders/wave-orchestration/waves")
                    .header("X-Tenant-Id", tenantId)
                    .header("X-Warehouse-Id", warehouseId)
                    .retrieve()
                    .body(Map.class);

            List<CopilotRow> waves = extractRowList(listResp);
            long failedCount = waves.stream().filter(w -> "BUILD_FAILED".equalsIgnoreCase(str(w.get("status")))).count();
            long awaitingManual = waves.stream().filter(w -> "BUILT_AWAITING_ALLOCATION".equalsIgnoreCase(str(w.get("status")))).count();
            long released = waves.stream().filter(w -> "ALLOCATED_AND_RELEASED_TO_PICKING".equalsIgnoreCase(str(w.get("status")))).count();

            return Map.of(
                    "totalWaves", waves.size(),
                    "buildFailedCount", failedCount,
                    "awaitingManualAllocationCount", awaitingManual,
                    "releasedToPickingCount", released,
                    "waves", waves
            );
        } catch (Exception ex) {
            return Map.of("error", "Unable to query wave service: " + ex.getMessage());
        }
    }

    /**
     * Tool 2: Query Live Inventory Balances with 15-Lottable (lottable01..15) & Shelf-Life Filtering.
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> queryLottableInventory(
            String tenantId,
            String warehouseId,
            String skuCode,
            String locationPrefix,
            String requiredGradeLot07,
            Integer expiringWithinDays) {
        try {
            String uri = (skuCode != null && !skuCode.isBlank())
                    ? "/api/v1/inventory/balances?skuCode=" + skuCode.trim()
                    : "/api/v1/inventory/balances";

            Map<String, Object> resp = inventoryClient.get()
                    .uri(uri)
                    .header("X-Tenant-Id", tenantId)
                    .header("X-Warehouse-Id", warehouseId)
                    .retrieve()
                    .body(Map.class);

            List<CopilotRow> all = extractRowList(resp);
            LocalDate today = LocalDate.now(ZoneOffset.UTC);
            List<CopilotRow> matched = new ArrayList<>();
            double totalAvail = 0.0;
            double totalReserved = 0.0;

            for (CopilotRow row : all) {
                if (locationPrefix != null && !locationPrefix.isBlank()
                        && !str(row.get("locationCode")).toUpperCase().startsWith(locationPrefix.trim().toUpperCase())) {
                    continue;
                }

                Map<?, ?> lottables = row.get("lottables") instanceof Map<?, ?> lm ? lm : Map.of();
                if (requiredGradeLot07 != null && !requiredGradeLot07.isBlank()) {
                    String grade = str(lottables.get("lottable07"));
                    if (!requiredGradeLot07.trim().equalsIgnoreCase(grade)) {
                        continue;
                    }
                }

                if (expiringWithinDays != null && expiringWithinDays > 0) {
                    String expStr = str(row.get("expiryDate"));
                    if (expStr.isBlank()) continue;
                    try {
                        long remDays = ChronoUnit.DAYS.between(today, LocalDate.parse(expStr));
                        if (remDays > expiringWithinDays) continue;
                        row.put("remainingShelfLifeDays", remDays);
                    } catch (Exception ignored) {
                        continue;
                    }
                }

                totalAvail += parseDouble(row.get("availableQty"), 0.0);
                totalReserved += parseDouble(row.get("reservedQty"), 0.0);
                matched.add(row);
            }

            return Map.of(
                    "matchedBalanceCount", matched.size(),
                    "totalAvailableUnits", Math.round(totalAvail * 1000.0) / 1000.0,
                    "totalReservedUnits", Math.round(totalReserved * 1000.0) / 1000.0,
                    "balances", matched
            );
        } catch (Exception ex) {
            return Map.of("error", "Unable to query inventory balances: " + ex.getMessage());
        }
    }

    /**
     * Tool 3: Diagnose Module 30 Print Spool Jobs & Outbound Pick Slip Handover Status.
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> diagnosePrintSpoolAndPickSlips(String tenantId, String warehouseId) {
        Map<String, Object> result = new LinkedHashMap<>();
        try {
            Map<String, Object> jobsResp = shippingClient.get()
                    .uri("/api/v1/shipping/printers/jobs")
                    .header("X-Tenant-Id", tenantId)
                    .header("X-Warehouse-Id", warehouseId)
                    .retrieve()
                    .body(Map.class);
            List<CopilotRow> jobs = extractRowList(jobsResp);
            List<CopilotRow> failedJobs = jobs.stream()
                    .filter(j -> "FAILED".equalsIgnoreCase(str(j.get("status"))))
                    .toList();
            result.put("totalPrintJobs", jobs.size());
            result.put("failedPrintJobsCount", failedJobs.size());
            result.put("failedPrintJobs", failedJobs);
        } catch (Exception ex) {
            result.put("printJobsError", ex.getMessage());
        }

        try {
            Map<String, Object> slipsResp = pickingClient.get()
                    .uri("/api/v1/picking/pickslips")
                    .header("X-Tenant-Id", tenantId)
                    .header("X-Warehouse-Id", warehouseId)
                    .retrieve()
                    .body(Map.class);
            List<CopilotRow> slips = extractRowList(slipsResp);
            long spooledCount = slips.stream()
                    .filter(s -> "SPOOLED".equalsIgnoreCase(str(s.get("printSpoolStatus"))))
                    .count();
            result.put("totalPickSlips", slips.size());
            result.put("spooledPickSlipsCount", spooledCount);
            result.put("recentPickSlips", slips.stream().limit(5).toList());
        } catch (Exception ex) {
            result.put("pickSlipsError", ex.getMessage());
        }

        return result;
    }

    /**
     * Tool 4: Run SuggestedLocationEngine for Optimal Putaway Bin Recommendation.
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> recommendPutawayLocation(
            String tenantId,
            String warehouseId,
            String skuCode,
            String itemType,
            double quantity,
            double unitWeightKg,
            double unitVolumeCbm) {
        try {
            Map<String, Object> reqBody = new LinkedHashMap<>();
            reqBody.put("skuCode", skuCode);
            reqBody.put("itemType", itemType != null && !itemType.isBlank() ? itemType : "AMBIENT");
            reqBody.put("quantity", Math.max(1.0, quantity));
            reqBody.put("unitWeightKg", unitWeightKg > 0 ? unitWeightKg : 5.0);
            reqBody.put("unitVolumeCbm", unitVolumeCbm > 0 ? unitVolumeCbm : 0.04);

            Map<String, Object> resp = putawayClient.post()
                    .uri("/api/v1/putaway/suggested-location/recommend")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("X-Tenant-Id", tenantId)
                    .header("X-Warehouse-Id", warehouseId)
                    .body(reqBody)
                    .retrieve()
                    .body(Map.class);

            if (resp != null && resp.get("data") instanceof Map<?, ?> data) {
                CopilotRow row = new CopilotRow();
                data.forEach((k, v) -> row.put(String.valueOf(k), v));
                return row;
            }
            return Map.of("error", "No location recommendation returned");
        } catch (Exception ex) {
            return Map.of("error", "SuggestedLocationEngine error: " + ex.getMessage());
        }
    }

    /**
     * Approved Action Executor (Invoked ONLY after explicit supervisor confirmation in Control Tower UI).
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> executeApprovedAction(
            String tenantId,
            String warehouseId,
            String actionType,
            String approvedBy,
            Map<String, Object> params) {

        String normalizedAction = actionType.trim().toUpperCase();
        Map<String, Object> outcome;

        switch (normalizedAction) {
            case "ALLOCATE_WAVE" -> {
                String waveNo = str(params.get("waveNumber")).toUpperCase();
                if (waveNo.isBlank()) throw new IllegalArgumentException("waveNumber is required");
                Map<String, Object> resp = orderClient.post()
                        .uri("/api/v1/orders/wave-orchestration/waves/{waveNo}/allocate", waveNo)
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Tenant-Id", tenantId)
                        .header("X-Warehouse-Id", warehouseId)
                        .body(Map.of("operatorId", approvedBy))
                        .retrieve()
                        .body(Map.class);
                outcome = Map.of("status", "EXECUTED", "action", normalizedAction, "waveNumber", waveNo, "result", resp != null ? resp : Map.of());
            }
            case "RETRY_PRINT_JOB" -> {
                String jobNo = str(params.get("jobNumber")).toUpperCase();
                if (jobNo.isBlank()) throw new IllegalArgumentException("jobNumber is required");
                String overridePrinter = str(params.get("overridePrinterCode"));
                String uri = overridePrinter.isBlank()
                        ? "/api/v1/shipping/printers/jobs/" + jobNo + "/retry"
                        : "/api/v1/shipping/printers/jobs/" + jobNo + "/retry?overridePrinterCode=" + overridePrinter;
                Map<String, Object> resp = shippingClient.post()
                        .uri(uri)
                        .header("X-Tenant-Id", tenantId)
                        .header("X-Warehouse-Id", warehouseId)
                        .retrieve()
                        .body(Map.class);
                outcome = Map.of("status", "EXECUTED", "action", normalizedAction, "jobNumber", jobNo, "result", resp != null ? resp : Map.of());
            }
            case "GENERATE_PICK_SLIP" -> {
                Map<String, Object> body = new LinkedHashMap<>();
                if (!str(params.get("waveNumber")).isBlank()) {
                    body.put("waveNumber", str(params.get("waveNumber")).toUpperCase());
                }
                body.put("assignedPickerId", str(params.get("assignedPickerId")).isBlank() ? "OP_PICK_01" : str(params.get("assignedPickerId")));
                body.put("autoSpoolToPrinter", true);
                body.put("generatedByOperatorId", approvedBy);
                Map<String, Object> resp = pickingClient.post()
                        .uri("/api/v1/picking/pickslips/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Tenant-Id", tenantId)
                        .header("X-Warehouse-Id", warehouseId)
                        .body(body)
                        .retrieve()
                        .body(Map.class);
                outcome = Map.of("status", "EXECUTED", "action", normalizedAction, "result", resp != null ? resp : Map.of());
            }
            default -> throw new IllegalArgumentException("Unsupported Copilot actionType: " + actionType);
        }

        outboxPublisher.recordEvent(
                tenantId,
                "CopilotActionExecution",
                normalizedAction + ":" + System.currentTimeMillis(),
                "COPILOT_APPROVED_ACTION_EXECUTED",
                "wms.analytics.events",
                Map.of(
                        "tenantId", tenantId,
                        "warehouseId", warehouseId,
                        "actionType", normalizedAction,
                        "approvedBy", approvedBy,
                        "parameters", params
                )
        );
        return outcome;
    }

    private List<CopilotRow> extractRowList(Map<String, Object> resp) {
        if (resp == null || !(resp.get("data") instanceof List<?> list)) {
            return List.of();
        }
        List<CopilotRow> rows = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Map<?, ?> m) {
                CopilotRow row = new CopilotRow();
                m.forEach((k, v) -> row.put(String.valueOf(k), v));
                rows.add(row);
            }
        }
        return rows;
    }

    public String str(Object val) {
        return (val != null && !"null".equalsIgnoreCase(String.valueOf(val))) ? String.valueOf(val).trim() : "";
    }

    public double parseDouble(Object val, double fallback) {
        if (val == null || "null".equalsIgnoreCase(String.valueOf(val))) return fallback;
        try { return Double.parseDouble(String.valueOf(val)); } catch (NumberFormatException ex) { return fallback; }
    }
}