package com.wms.inventory.kitting.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class KitBomComponent {

    @NotNull
    private Integer lineNumber;

    @NotBlank
    private String componentSkuCode;

    private String componentDescription;

    @NotBlank
    private String uom;                        // EACH | ROLL | METER | BOX | PACK

    @NotNull
    @Positive
    private Double quantityPerBatch;           // Quantity required to produce yieldQuantity of finished kit

    @Builder.Default
    private Double scrapAllowancePct = 0.0;    // Extra shrinkage/scrap buffer (e.g., 2.0 for 2%)

    @Builder.Default
    private boolean optionalComponent = false;

    @Builder.Default
    private List<String> substituteSkuCodes = new ArrayList<>();
}