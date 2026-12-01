package com.wms.shipping.loading.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LoadingExceptionLog {

    // WRONG_TRUCK_MISLOAD | OUT_OF_LIFO_SEQUENCE | DUPLICATE_SCAN | DOCK_MISMATCH | VEHICLE_MISMATCH | SHORT_LOAD
    private String exceptionType;
    private String scannedBarcode;
    private String expectedValue;
    private String details;
    private String operatorId;
    private Instant occurredAt;
}