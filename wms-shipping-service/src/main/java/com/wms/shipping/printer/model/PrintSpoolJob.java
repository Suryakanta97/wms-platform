package com.wms.shipping.printer.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "print_spool_jobs")
@CompoundIndex(name = "idx_tenant_wh_job_no", def = "{'tenantId': 1, 'warehouseId': 1, 'jobNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_printer_status", def = "{'tenantId': 1, 'warehouseId': 1, 'assignedPrinterCode': 1, 'status': 1}")
@CompoundIndex(name = "idx_tenant_wh_job_status", def = "{'tenantId': 1, 'warehouseId': 1, 'status': 1}")
public class PrintSpoolJob extends TenantAwareDocument {

    @NotBlank
    private String jobNumber;                  // e.g., PRT-2026-8F12A09B

    // Linked Module 19 ShippingLabel (optional for ad-hoc raw ZPL / BOL print jobs)
    private String labelNumber;
    private String labelType;                  // CARTON_LABEL | SHIPPING_LABEL | PALLET_LABEL | LPN_LABEL | BOL_DOCUMENT
    private String orderNumber;
    private String targetLpn;

    // Routing & Failover Metadata
    private String sourceStationCode;
    private String requestedPrinterCode;
    private String assignedPrinterCode;
    private boolean failoverTriggered = false;
    private String failoverReason;

    private String dispatchProtocol;           // RAW_TCP_SOCKET | EDGE_AGENT_PULL | SIMULATED_VIRTUAL
    private String formatLanguage;             // ZPL | EPL | PDF
    private Integer copies = 1;

    // Raw thermal ZPL II / EPL command buffer sent to printer hardware
    @NotBlank
    private String rawPrintPayload;

    // Retry & Execution Lifecycle
    private Integer attemptCount = 0;
    private Integer maxRetries = 3;
    private String failureReason;

    private String triggeredByOperatorId;
    private Instant queuedAt;
    private Instant dispatchedAt;
    private Instant completedAt;

    // QUEUED -> QUEUED_FOR_AGENT -> DISPATCHING -> COMPLETED | FAILED | CANCELLED
    private String status;

    private Map<String, Object> metadata;
}