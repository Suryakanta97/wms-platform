package com.wms.picking.sorting.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateSortSessionRequest {

    private String sessionNumber;

    @NotBlank
    private String waveNumber;

    // Optional subset of pick tasks; if omitted, loads all non-cancelled pick tasks in the wave
    private List<String> pickTaskNumbers;

    // BY_ORDER (default) | BY_DESTINATION | BY_SKU
    @Builder.Default
    private String sortMode = "BY_ORDER";

    @Builder.Default
    private String putWallOrSorterId = "PUTWALL-01";

    @Builder.Default
    private String packStationCode = "PACK-STN-01";

    private String ownerCustomerCode;
    private String assignedOperatorId;

    private Map<String, Object> customAttributes;
}