package com.wms.picking.pickslip.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "pick_slip_documents")
@CompoundIndex(name = "idx_tenant_wh_pslp_no", def = "{'tenantId': 1, 'warehouseId': 1, 'pickSlipNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_pslp_picker", def = "{'tenantId': 1, 'warehouseId': 1, 'assignedPickerId': 1, 'status': 1}")
public class PickSlipDocument extends TenantAwareDocument {

    @NotBlank
    private String pickSlipNumber;             // e.g., PSLP-2026-8F12A09B

    // WAVE_PICK_SLIP | ORDER_PICK_SLIP | PICKER_RUN_SHEET
    @NotBlank
    private String slipType;

    private String waveNumber;
    private String orderNumber;
    private String assignedPickerId;
    private String assignedPickerName;
    private String targetStagingOrPackStation;

    private Integer totalPickLines = 0;
    private Double totalUnitsToPick = 0.0;
    private Integer distinctAislesCount = 0;

    private List<PickSlipLine> lines = new ArrayList<>();

    // Human-readable formatted paper/handheld slip ready to hand to the picker
    private String printableHandoverSheet;

    private Instant generatedAt;
    private String generatedByOperatorId;
    private Instant handedOverAt;
    private Instant completedAt;

    // GENERATED -> HANDED_TO_PICKER -> COMPLETED | CANCELLED
    private String status;

    // Module 30 Printer Spooler Linkage
    private String printWorkstationId;         // e.g., PICK-DESK-01
    private String assignedPrinterCode;        // e.g., ZEBRA-PICK-01 or LASER-PICK-01
    private String printSpoolJobNumber;        // e.g., SPL-2026-8F12A09B
    private String printSpoolStatus;           // SPOOLED | QUEUED_ASYNC_RETRY | SKIPPED
    private String printSpoolError;
}