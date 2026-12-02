package com.wms.analytics.ai.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "ai_safety_stock_recommendations")
@CompoundIndex(name = "idx_tenant_wh_ss_rec_no", def = "{'tenantId': 1, 'warehouseId': 1, 'recommendationNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_ss_sku_status", def = "{'tenantId': 1, 'warehouseId': 1, 'skuCode': 1, 'status': 1}")
public class DynamicSafetyStockRecommendation extends TenantAwareDocument {

    @NotBlank
    private String recommendationNumber;       // e.g., SSR-2026-8F12A09B

    @NotBlank
    private String skuCode;

    private String skuDescription;
    private String combinedAbcXyzSegment;

    // Service Level & Lead-Time Inputs
    private Double targetServiceLevelPct;      // e.g., 99.0% for Class A, 95.0% for Class B, 90.0% for Class C
    private Double zScoreApplied;              // 2.33 (99%), 1.65 (95%), 1.28 (90%)
    private Double supplierLeadTimeDays;
    private Double leadTimeStdDevDays;

    // Current vs. AI-Recommended Thresholds
    private String pickFaceLocationCode;
    private Double currentMinThresholdQty;
    private Double currentMaxCapacityQty;

    private Double recommendedSafetyStockQty;
    private Double recommendedReorderPointQty;
    private Double recommendedPickFaceMinQty;
    private Double recommendedPickFaceMaxQty;
    private Double recommendedReplenishOrderQty;

    // Live Stock Position & Actionability
    private Double currentAvailableQty;
    private Double currentInTransitQty;
    private boolean reorderTriggeredNow;
    private String rationale;

    private Instant generatedAt;
    private String appliedByOperatorId;
    private Instant appliedAt;

    // RECOMMENDED -> APPLIED | DISMISSED
    private String status = "RECOMMENDED";
}