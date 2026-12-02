package com.wms.picking.pickslip.dto;

import lombok.Data;

import java.util.List;

@Data
public class GeneratePickSlipRequest {

    // WAVE_PICK_SLIP | ORDER_PICK_SLIP | PICKER_RUN_SHEET
    private String slipType = "PICKER_RUN_SHEET";

    private String waveNumber;
    private String orderNumber;
    private String assignedPickerId;
    private String assignedPickerName;
    private String targetStagingOrPackStation = "PACK-STN-01";
    private List<String> pickTaskNumbers;
    private boolean autoAssignOpenTasksToPicker = true;
    private String generatedByOperatorId = "PICK_DISPATCHER_01";
    private boolean autoSpoolToPrinter = true;
    private String printWorkstationId = "PICK-DESK-01";
    private String preferredPrinterCode;
    private Integer printCopies = 1;
}