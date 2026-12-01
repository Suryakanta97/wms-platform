package com.wms.order.wave.dto;

import lombok.Data;

import java.time.Instant;
import java.util.Map;

@Data
public class AutoPlanWaveRequest {

    private String waveNumber;

    // DISCRETE_ORDER | BATCH_PICK | ZONE_PICK | CLUSTER_PICK | FULL_PALLET
    private String waveType = "BATCH_PICK";

    // Optional filters to group matching ALLOCATED / PARTIALLY_ALLOCATED orders
    private String ownerCustomerCode;
    private String carrierCode;
    private String routeCode;
    private String priority;
    private String orderType;
    private Instant slaCutoffBefore;

    // Capacity caps per wave (e.g., max 20 orders or 500 units per wave cart/batch)
    private Integer maxOrders = 25;
    private Double maxUnits = 1000.0;

    private String stagingDockCode = "STAGE-OUT-01";
    private boolean releaseImmediately = false;
    private String operatorId = "AUTO_WAVE_ENGINE";

    private Map<String, Object> customAttributes;
}