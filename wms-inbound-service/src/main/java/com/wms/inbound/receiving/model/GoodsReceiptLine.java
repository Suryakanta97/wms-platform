package com.wms.inbound.receiving.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GoodsReceiptLine {

    @NotNull
    private Integer lineNumber;

    @NotBlank
    private String skuCode;

    private String skuDescription;

    @NotBlank
    private String uom;                        // EACH | CASE | KG | METER | ROLL

    @NotNull
    @PositiveOrZero
    private Double goodQty;

    @Builder.Default
    @PositiveOrZero
    private Double damagedQty = 0.0;

    // Auto-generated if operator scans an unlabelled pallet/roll/tote
    private String lpn;

    // Traceability attributes (Pharma FEFO & Textile dye-lot tracking)
    private String lotNumber;
    private LocalDate manufacturingDate;
    private LocalDate expiryDate;
    private List<String> serialNumbers;

    // Staging location where stock lands immediately after scan (e.g., STAGE-IN-01 or DOCK-IN-01)
    private String stagingLocationCode;

    // Customer/SKU rule flag: routes stock to QC_HOLD (Module 07) vs READY_FOR_PUTAWAY (Module 09)
    private boolean qcRequired;

    // QC_HOLD | READY_FOR_PUTAWAY | DAMAGED_HOLD | PUTAWAY_COMPLETED
    private String dispositionStatus;

    // Customer-specific attributes (e.g., dyeLot, grossRollWeightKg, coldChainTempCelsius)
    private Map<String, Object> customAttributes;
}