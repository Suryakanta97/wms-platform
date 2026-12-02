package com.wms.putaway.slotting.model;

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
@Document(collection = "sku_velocity_profiles")
@CompoundIndex(name = "idx_tenant_wh_vel_sku", def = "{'tenantId': 1, 'warehouseId': 1, 'skuCode': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_vel_abc", def = "{'tenantId': 1, 'warehouseId': 1, 'abcVelocityClass': 1}")
public class SkuVelocityProfile extends TenantAwareDocument {

    @NotBlank
    private String skuCode;

    private String skuDescription;
    private String ownerCustomerCode;

    // Rolling Pick & Demand Telemetry
    private long rollingPickHits = 0L;         // Number of pick task lines executed for this SKU
    private double rollingUnitsPicked = 0.0;   // Cumulative units picked
    private double averageQtyPerPick = 0.0;
    private double dailyPickVelocity = 0.0;    // Picks per active day

    // Pareto ABC Classification: A (Top 80% hits) | B (Next 15% hits) | C (Bottom 5% hits)
    private String abcVelocityClass = "C";
    private double cumulativeHitSharePct = 100.0;

    // Recommended Ergonomic Zone: GOLDEN_ZONE | LOWER_REACH | HIGH_BAY | COLD_CHAIN
    private String recommendedErgonomicTier = "HIGH_BAY";

    // Co-Location Affinity: SKUs frequently ordered alongside this SKU
    private List<String> coLocatedAffinitySkus = new ArrayList<>();

    private Instant lastPickedAt;
    private Instant lastClassifiedAt;

    private Map<String, Object> customAttributes;
}