package com.wms.analytics.ai.model;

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
@Document(collection = "ai_warehouse_anomalies")
@CompoundIndex(name = "idx_tenant_wh_anom_no", def = "{'tenantId': 1, 'warehouseId': 1, 'anomalyNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_anom_status", def = "{'tenantId': 1, 'warehouseId': 1, 'status': 1, 'severity': 1}")
public class WarehouseAnomalyFinding extends TenantAwareDocument {

    @NotBlank
    private String anomalyNumber;              // e.g., ANM-2026-8F12A09B

    // STOCKOUT_IMMINENT_RISK | EXPIRY_FEFO_RISK | DEMAND_SPIKE_OUTLIER |
    // SHRINKAGE_VARIANCE_PATTERN | DEAD_STOCK_CAPITAL_LOCK
    @NotBlank
    private String anomalyType;

    // CRITICAL | HIGH | MEDIUM | LOW
    @NotBlank
    private String severity;

    private Double confidenceScorePct;         // 0.0 - 100.0
    private String skuCode;
    private String locationCode;
    private String lpn;
    private String lotNumber;

    private String headline;
    private String detailedDiagnosis;
    private String recommendedAction;

    // Automated Remediation Linkage (e.g., Cycle Count Order Number created in Module 13)
    private String remediationDocumentType;
    private String remediationDocumentNumber;

    private Instant detectedAt;
    private String resolvedByOperatorId;
    private Instant resolvedAt;

    // OPEN -> REMEDIATED | ACKNOWLEDGED | DISMISSED
    private String status = "OPEN";

    private Map<String, Object> diagnosticMetrics;
}