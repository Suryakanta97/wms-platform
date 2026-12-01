package com.wms.analytics.kpi.model;

import com.wms.common.model.TenantAwareDocument;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "kpi_alert_records")
@CompoundIndex(name = "idx_tenant_wh_alert_no", def = "{'tenantId': 1, 'warehouseId': 1, 'alertNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_alert_status", def = "{'tenantId': 1, 'warehouseId': 1, 'status': 1, 'triggeredAt': -1}")
public class KpiAlertRecord extends TenantAwareDocument {

    private String alertNumber;                // e.g., ALT-2026-8F12A09B
    private String alertCategory;              // SHORT_PICK_ALERT | LOADING_MISLOAD_PREVENTED | ORDER_BACKORDER_ALERT | LOW_INVENTORY_ACCURACY | QC_REJECTION_ALERT
    private String severity;                   // CRITICAL | HIGH | MEDIUM
    private String referenceDocumentNumber;
    private String summaryMessage;

    private Instant triggeredAt;
    private String acknowledgedByOperatorId;
    private Instant acknowledgedAt;

    // OPEN -> ACKNOWLEDGED
    private String status = "OPEN";

    private Map<String, Object> contextData;
}