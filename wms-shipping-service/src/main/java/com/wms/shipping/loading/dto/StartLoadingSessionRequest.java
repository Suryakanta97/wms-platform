package com.wms.shipping.loading.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StartLoadingSessionRequest {

    private String verificationNumber;

    @NotBlank
    private String loadNumber;

    // Optional physical scan verification when opening the dock door
    private String scannedDockDoorCode;
    private String scannedVehicleNumber;

    @Builder.Default
    private boolean enforceLoadingSequence = false;

    private String operatorId;
    private Map<String, Object> customAttributes;
}