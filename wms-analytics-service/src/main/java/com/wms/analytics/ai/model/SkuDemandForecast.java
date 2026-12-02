package com.wms.analytics.ai.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "ai_sku_demand_forecasts")
@CompoundIndex(name = "idx_tenant_wh_fcst_no", def = "{'tenantId': 1, 'warehouseId': 1, 'forecastNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_fcst_sku", def = "{'tenantId': 1, 'warehouseId': 1, 'skuCode': 1}")
public class SkuDemandForecast extends TenantAwareDocument {

    @NotBlank
    private String forecastNumber;             // e.g., FCT-2026-8F12A09B

    @NotBlank
    private String skuCode;

    private String skuDescription;
    private String ownerCustomerCode;

    private LocalDate forecastGeneratedDate;
    private Integer horizonDays = 14;
    private Integer trainingWindowDays = 30;

    // ABC (Volume Share: A/B/C) + XYZ (Demand Volatility: X=CV<=0.25, Y=0.25<CV<=0.60, Z=CV>0.60)
    private String abcVolumeClass;             // A | B | C
    private String xyzVolatilityClass;         // X | Y | Z
    private String combinedAbcXyzSegment;      // e.g., AX, AY, AZ, BX, CZ

    // Statistical & Holt Smoothing Model Metrics
    private Double meanDailyDemand;
    private Double stdDevDailyDemand;
    private Double coefficientOfVariation;     // stdDev / mean
    private Double smoothedLevel;
    private Double dailyTrendSlope;            // Positive = growing demand, Negative = declining
    private String trendDirection;             // SURGING | GROWING | STABLE | DECLINING

    // Projected Horizon Totals
    private Double projectedDailyDemandP50;    // Expected median daily demand
    private Double projectedDailyDemandP95;    // 95th percentile upper bound daily demand
    private Double totalProjectedHorizonUnits;

    // Live Inventory Coverage Snapshot
    private Double currentAvailableQty;
    private Double currentInTransitQty;
    private Double estimatedDaysOfSupply;

    private List<DailyForecastPoint> dailyCurve = new ArrayList<>();

    private Instant generatedAt;
    private String modelAlgorithm = "HOLT_DOUBLE_EXPONENTIAL_SMOOTHING_V1";
    private Map<String, Object> customAttributes;

    @Data
    public static class DailyForecastPoint {
        private LocalDate date;
        private Double predictedUnitsP50;
        private Double upperBoundP95;
    }
}