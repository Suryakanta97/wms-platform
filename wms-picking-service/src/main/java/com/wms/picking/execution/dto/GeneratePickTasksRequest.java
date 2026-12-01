package com.wms.picking.execution.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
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
public class GeneratePickTasksRequest {

    @NotBlank
    private String waveNumber;

    // PIECE_PICK | CASE_PICK | PALLET_PICK | BATCH_PICK | ZONE_PICK | CLUSTER_PICK
    @Builder.Default
    private String pickMode = "BATCH_PICK";

    private String ownerCustomerCode;

    @Builder.Default
    private String priority = "NORMAL";

    @Builder.Default
    private String stagingOrPackLocationCode = "STAGE-OUT-01";

    @Valid
    @NotEmpty
    private List<PickAllocationInput> allocations;

    private Map<String, Object> customAttributes;
}