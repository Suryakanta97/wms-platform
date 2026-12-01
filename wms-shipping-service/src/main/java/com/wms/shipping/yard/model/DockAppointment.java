package com.wms.shipping.yard.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "dock_appointments")
@CompoundIndex(name = "idx_tenant_wh_apt_no", def = "{'tenantId': 1, 'warehouseId': 1, 'appointmentNumber': 1}", unique = true)
@CompoundIndex(name = "idx_wh_dock_window", def = "{'warehouseId': 1, 'scheduledDockDoorCode': 1, 'scheduledStartAt': 1}")
@CompoundIndex(name = "idx_tenant_wh_apt_status", def = "{'tenantId': 1, 'warehouseId': 1, 'status': 1}")
public class DockAppointment extends TenantAwareDocument {

    @NotBlank
    private String appointmentNumber;          // e.g., APT-2026-8F12A09B

    // INBOUND_RECEIVING | OUTBOUND_LOADING | LIVE_UNLOAD | DROP_TRAILER | RETURN_RMA
    @NotBlank
    private String appointmentType;

    private String ownerCustomerCode;          // Optional 3PL brand owner

    // Linked WMS Operational References
    private String asnNumber;                  // Module 04 Inbound ASN
    private String rmaNumber;                  // Module 24 Return RMA
    private String loadNumber;                 // Module 21 Outbound TruckLoad
    private String shipmentNumber;             // Module 23 ShipmentDispatch

    // Carrier & Vehicle Details
    @NotBlank
    private String carrierCode;

    private String transporterName;
    private String vehicleNumber;              // e.g., KA-01-HG-7890
    private String trailerNumber;
    private String vehicleType = "32FT_MXL";
    private String driverName;
    private String driverPhone;
    private String driverLicenseNumber;
    private String inboundSealNumber;
    private String outboundSealNumber;

    // Dock Door & Time Slot Reservation
    private String scheduledDockDoorCode;      // e.g., DOCK-OUT-01 or DOCK-IN-01

    @NotNull
    private Instant scheduledStartAt;

    @NotNull
    private Instant scheduledEndAt;

    private Integer gracePeriodMinutes = 30;
    private Integer freeDwellMinutes = 120;    // Free yard/dock turnaround window before detention applies

    // Current Physical Yard / Dock Position
    private String currentYardLocationCode;
    private String gateInPassNumber;
    private String gateOutPassNumber;

    // Timestamps & Turnaround SLA Metrics
    private Instant checkedInAt;
    private Long lateArrivalMinutes = 0L;
    private Instant spottedAtDockAt;
    private Instant workCompletedAt;
    private Instant checkedOutAt;
    private Long totalDwellMinutes = 0L;
    private Long detentionChargeableMinutes = 0L;

    // SCHEDULED -> CHECKED_IN_YARD -> SPOTTED_AT_DOCK -> WORK_COMPLETED -> CHECKED_OUT | NO_SHOW | CANCELLED
    private String status;

    private String remarks;
    private Map<String, Object> customAttributes;
}