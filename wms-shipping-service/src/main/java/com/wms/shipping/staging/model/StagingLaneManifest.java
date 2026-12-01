package com.wms.shipping.staging.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "staging_lane_manifests")
@CompoundIndex(name = "idx_tenant_wh_stg_no", def = "{'tenantId': 1, 'warehouseId': 1, 'stagingNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_stg_lane_status", def = "{'tenantId': 1, 'warehouseId': 1, 'stagingLocationCode': 1, 'status': 1}")
@CompoundIndex(name = "idx_tenant_wh_stg_route_cust", def = "{'tenantId': 1, 'warehouseId': 1, 'routeCode': 1, 'customerCode': 1, 'status': 1}")
public class StagingLaneManifest extends TenantAwareDocument {

    @NotBlank
    private String stagingNumber;              // e.g., STG-2026-8A12F09B

    // BY_DOCK | BY_ROUTE | BY_CUSTOMER | BY_ORDER
    @NotBlank
    private String stagingMode;

    // Physical outbound staging lane & loading dock door
    @NotBlank
    private String stagingLocationCode;        // e.g., STAGE-OUT-DOCK-01

    private String dockDoorCode;               // e.g., DOCK-OUT-01

    // Grouping / Routing Attributes
    private String carrierCode;
    private String routeCode;
    private String customerCode;
    private String customerName;
    private String ownerCustomerCode;          // Sub-customer/brand owner inside a shared 3PL warehouse

    // Consolidated Orders & Waves in this Staging Lane
    private List<String> waveNumbers = new ArrayList<>();
    private List<String> orderNumbers = new ArrayList<>();

    // Handling Unit Totals
    private Integer totalExpectedUnits = 0;
    private Integer totalStagedUnits = 0;
    private Double totalStagedWeightKg = 0.0;

    // Downstream Truck Load reference (populated by Module 21 Truck / Load Management)
    private String loadNumber;

    private List<StagedHandlingUnit> handlingUnits = new ArrayList<>();

    private Instant firstStagedAt;
    private Instant readyForLoadAt;

    // EXPECTED -> STAGING_IN_PROGRESS -> STAGED_READY_FOR_LOAD -> ASSIGNED_TO_LOAD | CANCELLED
    private String status;

    private String cancelReason;

    private Map<String, Object> customAttributes;
}