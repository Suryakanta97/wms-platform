package com.wms.inbound.workflow.dto;

import com.wms.inbound.workflow.model.Lottable15Attributes;
import lombok.Data;

import java.time.Instant;
import java.util.List;

@Data
public class ConvertPoToAsnRequest {

    private String asnNumber;                  // Auto-generated as ASN-<UUID> if omitted
    private String carrierCode = "DHL_FREIGHT";
    private String trailerNumber;
    private String dockDoorCode = "DOCK-IN-01";
    private Instant expectedArrivalAt;
    private boolean autoValidateAfterConversion = true;
    private String operatorId = "OP_INB_01";

    // Optional per-line lottable15 values and ship quantities (defaults to full open PO qty)
    private List<AsnLineOverride> lineOverrides;

    @Data
    public static class AsnLineOverride {
        private Integer lineNumber;
        private String skuCode;
        private Double shippedQty;
        private Lottable15Attributes lottables;
    }
}