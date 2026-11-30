package com.wms.inbound.qc.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "quality_inspections")
@CompoundIndex(name = "idx_tenant_wh_qc_no", def = "{'tenantId': 1, 'warehouseId': 1, 'inspectionNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_qc_lpn", def = "{'tenantId': 1, 'warehouseId': 1, 'lpn': 1}")
public class QualityInspection extends TenantAwareDocument {

    @NotBlank
    private String inspectionNumber;           // e.g., QC-2026-0401

    @NotBlank
    private String inspectionType;             // INBOUND_RECEIPT | IN_WAREHOUSE_HOLD | RMA_RETURN

    // Upstream references (Modules 02, 03, 06)
    private String grnNumber;
    private String asnNumber;
    private String poNumber;
    private String supplierCode;
    private String ownerCustomerCode;          // Sub-customer/brand owner inside a shared 3PL warehouse

    @NotBlank
    private String lpn;

    @NotBlank
    private String skuCode;

    private String uom;
    private String lotNumber;

    // Quantities & Sampling Plan
    private Double totalLotQty;
    private Double samplingPercent;            // e.g., 10.0 for 10% sampling, 100.0 for 100% inspection
    private Double sampleSizeQty;              // Computed required sample units/kg
    private Double inspectedSampleQty;
    private Double acceptedQty;
    private Double rejectedQty;

    // Physical Location Tracking
    private String currentLocationCode;        // e.g., STAGE-IN-01 or QC-BENCH-02
    private String quarantineLocationCode;     // e.g., ZONE-QUARANTINE-01 (used when rejectedQty > 0)

    // Inspector & Lifecycle
    private String inspectorId;
    private Instant startedAt;
    private Instant inspectedAt;

    // PENDING -> IN_PROGRESS -> ON_HOLD | PASSED | PARTIAL_PASS | REJECTED
    private String status;

    private String rejectionReasonCode;        // e.g., SHADE_MISMATCH, MOISTURE_DAMAGE, TEMP_EXCURSION, EXPIRED
    private String remarks;

    private List<QcCheckParameter> checkParameters;

    // Customer-specific lab/certificate metadata (e.g., labReportId, coaNumber, moisturePct)
    private Map<String, Object> customAttributes;
}