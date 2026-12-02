package com.wms.analytics.ai.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDate;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "ai_sku_daily_demand_history")
@CompoundIndex(
        name = "idx_tenant_wh_sku_dem_date",
        def = "{'tenantId': 1, 'warehouseId': 1, 'skuCode': 1, 'demandDate': 1}",
        unique = true
)
public class SkuDailyDemandHistory extends TenantAwareDocument {

    @NotBlank
    private String skuCode;

    private String skuDescription;
    private String ownerCustomerCode;

    @NotNull
    private LocalDate demandDate;

    private Double orderedUnits = 0.0;
    private Double pickedUnits = 0.0;
    private Double backorderedUnits = 0.0;
    private Long orderLinesCount = 0L;
    private Long shortPickIncidents = 0L;

    // Total unconstrained demand = max(orderedUnits, pickedUnits) + backorderedUnits
    private Double unconstrainedDemandUnits = 0.0;

    public void recalculateUnconstrainedDemand() {
        double base = Math.max(
                orderedUnits != null ? orderedUnits : 0.0,
                pickedUnits != null ? pickedUnits : 0.0
        );
        double backorder = backorderedUnits != null ? backorderedUnits : 0.0;
        this.unconstrainedDemandUnits = Math.round((base + backorder) * 1000.0) / 1000.0;
    }
}