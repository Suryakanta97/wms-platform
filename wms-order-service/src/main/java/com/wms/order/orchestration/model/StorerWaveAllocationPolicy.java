package com.wms.order.orchestration.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "storer_wave_allocation_policies")
@CompoundIndex(
        name = "idx_tenant_wh_storer_sku_policy",
        def = "{'tenantId': 1, 'warehouseId': 1, 'ownerCustomerCode': 1, 'skuCode': 1}",
        unique = true
)
public class StorerWaveAllocationPolicy extends TenantAwareDocument {

    @NotBlank
    private String ownerCustomerCode;          // Storer Code (e.g., STORER_NIKE_01)

    // "*" for Storer-wide default policy, or specific SKU code when skuLevelRuleOverrideEnabled = true
    private String skuCode = "*";

    private String policyName;

    // Master switch on Storer policy: if true, SKU-specific policies override Storer defaults
    private boolean skuLevelRuleOverrideEnabled = true;

    // --- Wave Build Validation Rules ---
    private boolean requireSkuActiveForBuild = true;
    private boolean requireInventoryPresentForBuild = true;
    private boolean allowPartialWaveBuild = false;
    private Integer minRemainingShelfLifeDays = 15;
    private List<String> allowedSourceZones = new ArrayList<>();

    // --- 15 Lottable Rules (lottable01 .. lottable15) ---
    private List<String> mandatoryLottables = List.of("lottable01");
    private Map<String, String> requiredLottableValues;    // e.g., {"lottable07": "GRADE_A", "lottable09": "CLEARED"}
    private boolean strictLottableOrderMatch = true;

    // --- Allocation & Fulfillment Mode ---
    // FEFO | FIFO | LIFO | STRICT_LOTTABLE
    private String allocationStrategy = "FEFO";

    // AUTOMATED (allocates immediately after Wave Build) | MANUAL (requires explicit supervisor allocation call)
    private String allocationMode = "AUTOMATED";

    // When true, auto-creates picking tasks & cartonization queue in wms-picking-service upon allocation
    private boolean autoReleaseToPickingAfterAllocation = true;
    private boolean autoGeneratePickSlip = true;

    private boolean active = true;
    // Step 7 (Config-Dependent): If true, generates Load Plan + Ship Ref before Wave Release; if false, generates at Dispatch Prep
    private boolean generateLoadBeforePicking = false;

    // Step 12 (Optional): If true, routes picked items through Sorting / Consolidation station before Packing
    private boolean requireOrderSorting = false;
}