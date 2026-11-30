package com.wms.inbound.knitting.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FabricRoll {

    private String rollNumber;                 // e.g., ROLL-2026-90001
    private String rollLpn;                    // Barcode label LPN affixed to roll core
    private String fabricSkuCode;              // e.g., FAB-SJ-180GSM-GRG
    private String machineCode;                // e.g., CIRC-KNIT-M04
    private String shiftCode;                  // SHIFT_A | SHIFT_B | SHIFT_C
    private String knitterOperatorId;

    // Physical roll specifications
    private Double netWeightKg;
    private Double grossWeightKg;
    private Double lengthMeters;
    private Double actualGsm;
    private Double widthInches;

    // Full lot genealogy linking finished roll back to raw yarn lots
    private String fabricLotNumber;
    private List<String> consumedYarnLots;

    private String stagingLocationCode;        // e.g., KNIT-OUT-STAGE-01
    private boolean qcRequired;

    // QC_HOLD | READY_FOR_PUTAWAY | PUTAWAY_COMPLETED | REJECTED
    private String dispositionStatus;

    private Instant producedAt;
    private Map<String, Object> customAttributes;
}