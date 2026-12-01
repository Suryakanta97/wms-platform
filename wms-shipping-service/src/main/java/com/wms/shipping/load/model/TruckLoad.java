package com.wms.shipping.load.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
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
@Document(collection = "truck_loads")
@CompoundIndex(name = "idx_tenant_wh_load_no", def = "{'tenantId': 1, 'warehouseId': 1, 'loadNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_load_status", def = "{'tenantId': 1, 'warehouseId': 1, 'status': 1}")
@CompoundIndex(name = "idx_wh_out_dock_status", def = "{'warehouseId': 1, 'outboundDockDoorCode': 1, 'status': 1}")
public class TruckLoad extends TenantAwareDocument {

    @NotBlank
    private String loadNumber;                 // e.g., LOAD-2026-0001

    // FTL | LTL | MILK_RUN | PARCEL_LINEHAUL | INTER_SITE_TRANSFER
    @NotBlank
    private String loadType;

    // Optional sub-customer/brand owner inside a shared 3PL warehouse
    private String ownerCustomerCode;

    // Route & Carrier Planning
    private String carrierCode;                // e.g., VRL_LOGISTICS | BLUEDART | DHL
    private String transporterName;
    private String routeCode;                  // e.g., ROUTE-SOUTH-BLR-01
    private String outboundDockDoorCode;       // e.g., DOCK-OUT-01

    // Truck & Driver Allocation
    private String vehicleNumber;              // e.g., KA-01-HG-7890
    private String vehicleType;                // 20FT_CONTAINER | 32FT_MXL | LCV | REEFER
    private String driverName;
    private String driverPhone;
    private String driverLicenseNumber;
    private String outboundGateEntryNumber;
    private String trailerSealNumber;          // Applied once loading verification completes

    // Vehicle Capacity Limits
    @Positive
    private Double maxWeightCapacityKg = 15000.0;

    @Positive
    private Double maxVolumeCapacityCbm = 45.0;

    @Positive
    private Integer maxPalletCapacity = 20;

    // Live Planned & Loaded Utilization Metrics
    private Double plannedWeightKg = 0.0;
    private Double plannedVolumeCbm = 0.0;
    private Double plannedPalletEquivalents = 0.0;
    private Double weightUtilizationPct = 0.0;
    private Double volumeUtilizationPct = 0.0;
    private Double palletUtilizationPct = 0.0;

    private Integer totalPlannedUnits = 0;
    private Integer totalLoadedUnits = 0;

    // Linked Staging Manifests & Orders
    private List<String> stagingNumbers = new ArrayList<>();
    private List<String> orderNumbers = new ArrayList<>();
    private List<LoadStopPlan> stops = new ArrayList<>();
    private List<PlannedLoadUnit> plannedUnits = new ArrayList<>();

    // Schedule & Execution Timestamps
    private Instant scheduledDepartureAt;
    private Instant dockedAt;
    private Instant loadingStartedAt;
    private Instant loadingCompletedAt;
    private Instant dispatchedAt;

    // PLANNED -> TRUCK_ASSIGNED -> DOCKED_FOR_LOADING -> LOADING_IN_PROGRESS -> LOADED_VERIFIED -> DISPATCHED | CANCELLED
    private String status;

    private String cancelReason;

    private Map<String, Object> customAttributes;
}