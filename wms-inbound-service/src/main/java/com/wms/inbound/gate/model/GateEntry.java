package com.wms.inbound.gate.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "gate_entries")
@CompoundIndex(name = "idx_tenant_wh_gate_no", def = "{'tenantId': 1, 'warehouseId': 1, 'gateEntryNumber': 1}", unique = true)
@CompoundIndex(name = "idx_wh_vehicle_status", def = "{'warehouseId': 1, 'vehicleNumber': 1, 'status': 1}")
public class GateEntry extends TenantAwareDocument {

    @NotBlank
    private String gateEntryNumber;            // e.g., GATE-2026-0091

    @NotBlank
    private String gateCode;                   // e.g., GATE-IN-NORTH

    @NotBlank
    private String movementDirection;          // INBOUND | OUTBOUND | EMPTY_RETURN

    // Optional sub-customer/brand owner inside a shared 3PL warehouse
    private String ownerCustomerCode;

    // Vehicle & Driver Information
    @NotBlank
    private String vehicleNumber;              // e.g., KA-01-AB-4321

    private String vehicleType;                // 20FT_CONTAINER | 32FT_MXL | LCV | REEFER
    private String carrierCode;
    private String transporterName;

    @NotBlank
    private String driverName;

    @NotBlank
    private String driverLicenseNumber;

    private String driverPhone;
    private String helperName;

    // Operational Document References (Links to Modules 02, 03, and 04)
    private String appointmentNumber;
    private List<String> asnNumbers;
    private List<String> poNumbers;

    // Security & Weighbridge
    private SecurityInspection securityInspection;
    private Double grossWeightKg;
    private Double tareWeightKg;
    private Double netWeightKg;

    // Gate Timestamps & Security Officers
    private String entrySecurityGuardId;
    private Instant gateInAt;

    private String exitSecurityGuardId;
    private String gateOutPassNumber;
    private Instant gateOutAt;

    // GATE_IN -> YARD_WAITING -> AT_DOCK -> READY_FOR_EXIT -> GATE_OUT | REJECTED_AT_GATE
    private String status;

    private String rejectionReason;

    private Map<String, Object> customAttributes;
}