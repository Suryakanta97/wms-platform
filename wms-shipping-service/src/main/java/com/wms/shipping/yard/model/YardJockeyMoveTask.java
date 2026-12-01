package com.wms.shipping.yard.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "yard_jockey_move_tasks")
@CompoundIndex(name = "idx_tenant_wh_yjm_no", def = "{'tenantId': 1, 'warehouseId': 1, 'moveTaskNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_yjm_status", def = "{'tenantId': 1, 'warehouseId': 1, 'status': 1}")
public class YardJockeyMoveTask extends TenantAwareDocument {

    @NotBlank
    private String moveTaskNumber;             // e.g., YJM-2026-8F12A09B

    // SPOT_TO_DOCK | PULL_FROM_DOCK | YARD_RELOCATE
    @NotBlank
    private String moveType;

    private String appointmentNumber;
    private String vehicleNumber;
    private String trailerNumber;

    @NotBlank
    private String fromYardLocationCode;

    @NotBlank
    private String toYardLocationCode;

    private String priority = "NORMAL";        // URGENT | HIGH | NORMAL
    private String assignedJockeyId;
    private Instant requestedAt;
    private Instant completedAt;

    // PENDING -> IN_PROGRESS -> COMPLETED | CANCELLED
    private String status;
}