package com.wms.picking.wcs.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "wcs_robot_missions")
@CompoundIndex(name = "idx_tenant_wh_msn_no", def = "{'tenantId': 1, 'warehouseId': 1, 'missionNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_msn_status", def = "{'tenantId': 1, 'warehouseId': 1, 'status': 1}")
public class WcsRobotMission extends TenantAwareDocument {

    @NotBlank
    private String missionNumber;              // e.g., MSN-2026-8F12A09B

    // G2P_POD_RETRIEVAL | TOTE_POINT_TO_POINT | PUTAWAY_POD_SHUTTLE | POD_RETURN_TO_STORAGE | BATTERY_CHARGE_RETURN
    @NotBlank
    private String missionType;

    private Integer priority = 5;              // 1 (Highest / Urgent SLA) to 10 (Lowest)

    // Assigned AMR / AGV Robot
    private String assignedDeviceCode;
    private String zoneCode;

    // Linked WMS Operational References
    private String referenceDocumentType;      // PICK_TASK | PUTAWAY_TASK | SORT_SESSION | SYSTEM_BATTERY
    private String referenceDocumentNumber;
    private String podOrToteLpn;               // Pod or tote barcode carried by the robot
    private String skuCode;
    private Double targetQuantity;

    // Navigation Path
    @NotBlank
    private String sourceLocationNode;

    @NotBlank
    private String destinationLocationNode;

    private String targetStationCode;          // e.g., G2P-PICK-STN-01

    // Execution Telemetry & Timestamps
    private Double estimatedTravelDistanceMeters = 0.0;
    private Instant queuedAt;
    private Instant dispatchedAt;
    private Instant arrivedAtStationAt;
    private Instant completedAt;
    private String abortOrFaultReason;

    // QUEUED -> DISPATCHED -> IN_TRANSIT -> ARRIVED_AT_STATION -> COMPLETED | ABORTED_FAULT
    private String status;

    private Map<String, Object> metadata;
}