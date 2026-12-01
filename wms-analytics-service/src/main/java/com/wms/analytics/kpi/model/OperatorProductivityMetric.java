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
@Document(collection = "operator_productivity_metrics")
@CompoundIndex(
        name = "idx_tenant_wh_date_op_func",
        def = "{'tenantId': 1, 'warehouseId': 1, 'metricDate': 1, 'operatorId': 1, 'functionalArea': 1}",
        unique = true
)
public class OperatorProductivityMetric extends TenantAwareDocument {

    private LocalDate metricDate;
    private String operatorId;
    private String functionalArea;             // RECEIVING | PUTAWAY | REPLENISHMENT | PICKING | SORTING | PACKING | STAGING | LOADING | RETURNS | INVENTORY_AUDIT

    private long tasksOrScansCompleted = 0L;
    private double unitsProcessed = 0.0;
    private long exceptionsOrErrorsCount = 0L;

    private Instant firstActiveAt;
    private Instant lastActiveAt;
}