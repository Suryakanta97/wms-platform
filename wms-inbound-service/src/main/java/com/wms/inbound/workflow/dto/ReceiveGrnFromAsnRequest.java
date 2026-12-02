package com.wms.inbound.workflow.dto;

import com.wms.inbound.workflow.model.Lottable15Attributes;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import lombok.Data;

import java.util.List;

@Data
public class ReceiveGrnFromAsnRequest {

    private String grnNumber;                  // Auto-generated as GRN-<UUID> if omitted

    @NotBlank
    private String asnNumber;

    private String receivingDockLocation = "DOCK-IN-01";
    private String receivedByOperatorId = "OP_RCV_01";
    private boolean triggerPutawayEligibleEvent = true;

    // Optional per-line receiving quantities, LPNs, and lottable overrides (defaults to full ASN line quantities & lottables)
    private List<GrnLineReceipt> lines;

    @Data
    public static class GrnLineReceipt {
        @NotBlank
        private String skuCode;

        @Positive
        private Double goodQty;

        private Double damagedQty = 0.0;
        private String lpn;                    // Auto-generated as LPN-<UUID> if omitted
        private String dispositionStatus = "READY_FOR_PUTAWAY"; // READY_FOR_PUTAWAY | QC_HOLD
        private String itemType = "AMBIENT";
        private Double unitWeightKg;
        private Double unitVolumeCbm;
        private Lottable15Attributes lottableOverrides;
    }
}