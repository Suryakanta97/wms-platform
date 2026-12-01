package com.wms.picking.cartonization.model;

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
@Document(collection = "cartonization_plans")
@CompoundIndex(name = "idx_tenant_wh_ctn_plan_no", def = "{'tenantId': 1, 'warehouseId': 1, 'planNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_ctn_order", def = "{'tenantId': 1, 'warehouseId': 1, 'orderNumber': 1, 'status': 1}")
public class CartonizationPlan extends TenantAwareDocument {

    @NotBlank
    private String planNumber;                 // e.g., CTNP-2026-4B81C20D

    @NotBlank
    private String orderNumber;

    private String waveNumber;
    private String sortSessionNumber;
    private String customerCode;
    private String ownerCustomerCode;          // Sub-customer/brand owner inside a shared 3PL warehouse

    // FFD_3D_VOLUME_WEIGHT | SINGLE_CARTON_FIT | SIOC_DIRECT
    private String optimizationAlgorithm;

    private Integer totalCartonsPlanned;
    private Double totalItemsQuantity;
    private Double totalEstimatedGrossWeightKg;
    private Double averageVolumeUtilizationPct;
    private Double totalEstimatedPackagingCost;

    private List<PlannedCarton> plannedCartons = new ArrayList<>();

    private String plannedByOperatorId;
    private Instant plannedAt;

    // PLANNED -> APPLIED_TO_PACKING -> SUPERSEDED | CANCELLED
    private String status;

    private Map<String, Object> customAttributes;
}