package com.wms.shipping.edi.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GenerateOutboundEdiRequest {

    @NotBlank
    private String shipmentNumber;

    // Optional trading partner code; if omitted, uses partner matching carrierCode or tenant default
    private String partnerCode;

    // 856 (Advance Ship Notice) | 945 (Warehouse Shipping Advice) | ALL (generates both)
    @Builder.Default
    private String transactionSetCode = "ALL";

    @Builder.Default
    private String operatorId = "EDI_ENGINE";
}