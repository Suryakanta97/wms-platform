package com.wms.order.wave.dto;

import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
public class CreateWaveRequest {

    // Optional; auto-generated as WAVE-<UUID> if omitted
    private String waveNumber;

    // DISCRETE_ORDER | BATCH_PICK | ZONE_PICK | CLUSTER_PICK | FULL_PALLET
    private String waveType = "BATCH_PICK";

    private String ownerCustomerCode;
    private String carrierCode;
    private String routeCode;
    private String priority = "NORMAL";
    private String stagingDockCode = "STAGE-OUT-01";

    @NotEmpty
    private List<String> orderNumbers;

    // When true, immediately releases wave to Picking upon creation
    private boolean releaseImmediately = false;

    private String operatorId = "WAVE_PLANNER";

    private Map<String, Object> customAttributes;
}