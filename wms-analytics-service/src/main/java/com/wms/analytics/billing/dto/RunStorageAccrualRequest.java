package com.wms.analytics.billing.dto;

import lombok.Data;

import java.time.LocalDate;

@Data
public class RunStorageAccrualRequest {

    private LocalDate accrualDate;             // Defaults to today (UTC)
    private String ownerCustomerCode;

    // PALLET_COUNT (unique LPNs) | BIN_COUNT (unique locations) | UNIT_QTY (sum of onHandQty)
    private String storageBasis = "LPN_DAY";
    private String operatorId = "BILLING_SCHEDULER";
}