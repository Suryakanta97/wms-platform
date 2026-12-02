package com.wms.picking.wcs.dto;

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
public class DispatchWcsMissionRequest {

    // G2P_POD_RETRIEVAL | TOTE_POINT_TO_POINT | PUTAWAY_POD_SHUTTLE | POD_RETURN_TO_STORAGE | BATTERY_CHARGE_RETURN
    @NotBlank
    private String missionType;

    @Builder.Default
    private Integer priority = 5;

    // Optional explicit AMR/AGV code; if omitted, auto-selects healthiest IDLE robot in zone
    private String preferredDeviceCode;
    private String zoneCode;

    private String referenceDocumentType;
    private String referenceDocumentNumber;
    private String podOrToteLpn;
    private String skuCode;
    private Double targetQuantity;

    @NotBlank
    private String sourceLocationNode;

    @NotBlank
    private String destinationLocationNode;

    private String targetStationCode;
    private Double estimatedTravelDistanceMeters;
    private Map<String, Object> metadata;
}