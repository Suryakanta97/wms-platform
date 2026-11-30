package com.wms.inbound.asn.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AsnLine {

    @NotNull
    private Integer lineNumber;

    // Allows a single ASN/truck to consolidate multiple POs for the same customer
    private String poNumber;
    private Integer poLineNumber;

    @NotBlank
    private String skuCode;

    private String skuDescription;

    @NotBlank
    private String uom;                        // EACH | CASE | KG | METER | ROLL

    @NotNull
    @Positive
    private Double shippedQty;

    @Builder.Default
    private Double receivedQty = 0.0;

    @Builder.Default
    private Double damagedQty = 0.0;

    // Optional supplier pre-assigned License Plate Number / SSCC pallet or roll barcode
    private String preAssignedLpn;

    // Traceability fields (used by Pharma FEFO & Textile dye-lot rules)
    private String lotNumber;
    private LocalDate manufacturingDate;
    private LocalDate expiryDate;

    @Builder.Default
    private String lineStatus = "EXPECTED";    // EXPECTED | PARTIALLY_RECEIVED | RECEIVED | DISCREPANCY

    // Customer-specific attributes (e.g., dyeLot, rollLengthMeters, grossWeightKg, coldChainTemp)
    private Map<String, Object> customAttributes;

    public double getRemainingExpectedQty() {
        double received = receivedQty != null ? receivedQty : 0.0;
        return Math.max(0.0, shippedQty - received);
    }
}