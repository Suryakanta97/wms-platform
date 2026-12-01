package com.wms.inbound.returns.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReturnLineItem {

    @NotNull
    private Integer lineNumber;

    private Integer originalOrderLineNumber;

    @NotBlank
    private String skuCode;

    private String skuDescription;

    @NotBlank
    private String uom;                        // EACH | CASE | KG | METER | ROLL

    private String lotNumber;

    @Builder.Default
    private List<String> serialNumbers = new ArrayList<>();

    @NotNull
    @Positive
    private Double authorizedQty;

    @Builder.Default
    private Double receivedQty = 0.0;

    // Split Disposition Quantities (must sum to receivedQty upon disposition)
    @Builder.Default
    private Double restockQty = 0.0;           // Routed to Putaway (Module 09) & Available Stock (Module 10)

    @Builder.Default
    private Double refurbishOrHoldQty = 0.0;   // Routed to Quarantine / QC Inspection (Module 07)

    @Builder.Default
    private Double scrapQty = 0.0;             // Written off as damaged/unsellable scrap

    @Builder.Default
    private Double vendorReturnQty = 0.0;      // Staged for Return-to-Vendor (RTV) claim

    // DAMAGED_IN_TRANSIT | WRONG_ITEM_SHIPPED | DEFECTIVE_QUALITY | SHADE_MISMATCH | CUSTOMER_REMORSE | EXPIRED_SHORT_DATED
    @NotBlank
    private String returnReasonCode;

    // GRADE_A_SEALED | GRADE_B_OPEN_BOX | GRADE_C_DAMAGED | DEFECTIVE | CONTAMINATED
    private String conditionGrade;

    private String assignedReturnLpn;          // LPN barcode affixed at returns dock (e.g., LPN-RMA-...)
    private String qcInspectionNumber;         // Linked Module 07 QualityInspection if escalated to QC
    private String inspectorRemarks;

    // Credit & Restocking Fee Calculation
    private Double unitRefundAmount;

    @Builder.Default
    private Double restockingFeeAmount = 0.0;

    @Builder.Default
    private Double netCreditAmount = 0.0;

    // AUTHORIZED -> RECEIVED -> DISPOSITIONED
    @Builder.Default
    private String lineStatus = "AUTHORIZED";

    private Instant receivedAt;
    private Instant dispositionedAt;

    private Map<String, Object> customAttributes;
}