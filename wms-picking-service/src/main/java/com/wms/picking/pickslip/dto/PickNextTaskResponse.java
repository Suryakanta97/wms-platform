package com.wms.picking.pickslip.dto;

import com.wms.picking.pickslip.model.PickSlipDocument;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PickNextTaskResponse {

    private boolean taskAvailable;
    private String message;
    private String pickerOperatorId;

    // Next Task Details & Item Location
    private String pickTaskNumber;
    private String waveNumber;
    private String orderNumber;
    private String priority;

    private String zoneCode;
    private String aisleCode;
    private String locationCode;
    private String sourceLpn;
    private String lotNumber;
    private String expiryDate;

    private String skuCode;
    private String skuDescription;
    private Double quantityToPick;
    private String uom;

    private Integer estimatedWalkDistanceMeters;
    private String taskStatus;

    // Attached PickSlip ready for handover
    private PickSlipDocument pickSlip;
}