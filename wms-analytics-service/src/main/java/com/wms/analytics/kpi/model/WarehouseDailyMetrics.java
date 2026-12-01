package com.wms.analytics.kpi.model;

import com.wms.common.model.TenantAwareDocument;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.time.LocalDate;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "warehouse_daily_metrics")
@CompoundIndex(
        name = "idx_tenant_wh_metric_date",
        def = "{'tenantId': 1, 'warehouseId': 1, 'metricDate': 1}",
        unique = true
)
public class WarehouseDailyMetrics extends TenantAwareDocument {

    private LocalDate metricDate;

    // --- Inbound & Quality Control Throughput ---
    private long grnCompletedCount = 0L;
    private double totalUnitsReceived = 0.0;
    private long qcInspectionsCompleted = 0L;
    private double qcAcceptedUnits = 0.0;
    private double qcRejectedUnits = 0.0;

    // --- Putaway & Replenishment Throughput ---
    private long putawayTasksCompleted = 0L;
    private double totalUnitsPutaway = 0.0;
    private long replenishmentTasksCompleted = 0L;
    private double totalUnitsReplenished = 0.0;

    // --- Inventory Accuracy & Transfers ---
    private long cycleCountsPosted = 0L;
    private double cycleCountAccuracySumPct = 0.0;
    private long stockTakesPosted = 0L;
    private double stockTakeAccuracySumPct = 0.0;
    private long transfersCompleted = 0L;
    private double totalUnitsTransferred = 0.0;

    // --- Outbound Order, Wave, Pick, Pack & Dispatch Throughput ---
    private long ordersCreatedCount = 0L;
    private long ordersAllocatedCount = 0L;
    private long ordersBackorderedCount = 0L;
    private long wavesReleasedCount = 0L;

    private long pickTasksCompleted = 0L;
    private double totalUnitsPicked = 0.0;
    private long shortPickExceptionsCount = 0L;

    private long sortSessionsCompleted = 0L;
    private long cartonsSealedCount = 0L;
    private long ordersPackedCount = 0L;
    private long labelsPrintedCount = 0L;

    private long loadsDispatchedCount = 0L;
    private long ordersShippedCount = 0L;
    private long handlingUnitsDispatchedCount = 0L;
    private double totalWeightDispatchedKg = 0.0;
    private long loadingMisloadsPreventedCount = 0L;

    // --- Reverse Logistics (Returns) ---
    private long rmasCreatedCount = 0L;
    private long rmasDispositionedCount = 0L;
    private double rmaRestockedUnits = 0.0;
    private double rmaQuarantinedUnits = 0.0;
    private double rmaScrappedUnits = 0.0;

    private Instant lastEventAt;

    public double getQcPassRatePct() {
        double total = qcAcceptedUnits + qcRejectedUnits;
        return total > 0.0 ? Math.round((qcAcceptedUnits / total) * 10000.0) / 100.0 : 100.0;
    }

    public double getAverageInventoryAccuracyPct() {
        long samples = cycleCountsPosted + stockTakesPosted;
        if (samples == 0L) {
            return 100.0;
        }
        double sum = cycleCountAccuracySumPct + stockTakeAccuracySumPct;
        return Math.round((sum / samples) * 100.0) / 100.0;
    }

    public double getOrderFillRatePct() {
        long totalProcessed = ordersAllocatedCount + ordersBackorderedCount;
        return totalProcessed > 0L
                ? Math.round(((double) ordersAllocatedCount / totalProcessed) * 10000.0) / 100.0
                : 100.0;
    }
}