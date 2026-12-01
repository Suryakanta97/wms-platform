package com.wms.inventory.transfer.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class DispatchTransferRequest {

    @NotBlank
    private String operatorId;

    private String carrierCode;
    private String vehicleNumber;
    private String driverName;
    private String waybillOrEwayBillNumber;
    private String sealNumber;
}