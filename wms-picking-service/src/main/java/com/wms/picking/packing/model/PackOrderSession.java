package com.wms.picking.packing.model;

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
@Document(collection = "pack_order_sessions")
@CompoundIndex(name = "idx_tenant_wh_pack_no", def = "{'tenantId': 1, 'warehouseId': 1, 'sessionNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_pack_order", def = "{'tenantId': 1, 'warehouseId': 1, 'orderNumber': 1, 'status': 1}")
public class PackOrderSession extends TenantAwareDocument {

    @NotBlank
    private String sessionNumber;              // e.g., PCKS-2026-7C12E09A

    @NotBlank
    private String orderNumber;

    private String waveNumber;
    private String sortSessionNumber;
    private String cartonizationPlanNumber;    // Linked Module 17 plan if available

    private String customerCode;
    private String ownerCustomerCode;          // Sub-customer/brand owner inside a shared 3PL warehouse

    private String packStationCode;            // e.g., PACK-STN-01
    private String stagingDockCode;            // Destination staging lane for Module 20 (e.g., STAGE-OUT-DOCK-01)
    private String carrierCode;
    private String priority;                   // SAME_DAY | URGENT | HIGH | NORMAL

    private Double totalExpectedUnits = 0.0;
    private Double totalPackedUnits = 0.0;
    private Integer totalSealedCartons = 0;
    private Double totalActualGrossWeightKg = 0.0;

    private List<ExpectedPackItem> expectedItems = new ArrayList<>();
    private List<PackedCarton> cartons = new ArrayList<>();

    private String assignedOperatorId;
    private Instant startedAt;
    private Instant completedAt;

    // QUEUED -> OPEN -> PACKING_IN_PROGRESS -> PACKED_AND_SEALED | CANCELLED
    private String status;

    private String cancelReason;

    private Map<String, Object> customAttributes;
}