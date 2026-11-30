package com.wms.inbound.appointment.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "inbound_appointments")
@CompoundIndex(name = "idx_tenant_wh_appt", def = "{'tenantId': 1, 'warehouseId': 1, 'appointmentNumber': 1}", unique = true)
@CompoundIndex(name = "idx_wh_dock_slot", def = "{'warehouseId': 1, 'dockDoorCode': 1, 'slotStart': 1, 'slotEnd': 1}")
public class InboundAppointment extends TenantAwareDocument {

    @NotBlank
    private String appointmentNumber;          // e.g., APPT-2026-0301

    @NotBlank
    private String dockDoorCode;               // References StorageLocation (locationType = DOCK), e.g., DOCK-IN-01

    private String appointmentType;            // LIVE_UNLOAD | DROP_TRAILER | PARCEL_COURIER | COLD_CHAIN

    // Optional sub-customer/brand owner inside a shared 3PL warehouse
    private String ownerCustomerCode;

    private String supplierCode;
    private String supplierName;
    private String carrierCode;

    // One truck/appointment can deliver multiple ASNs for the same customer
    private List<String> asnNumbers;

    // Expected Vehicle & Driver details (verified on arrival by Module 05 Gate Management)
    private String vehicleNumber;
    private String vehicleType;                // 20FT_CONTAINER | 32FT_MXL | LCV | REEFER
    private String driverName;
    private String driverPhone;

    @NotNull
    private Instant slotStart;

    @NotNull
    private Instant slotEnd;

    private Instant actualCheckInAt;
    private Instant dockedAt;
    private Instant unloadingCompletedAt;

    private String gateEntryId;                // Populated when vehicle checks in at security gate

    // SCHEDULED -> CHECKED_IN -> DOCKED -> UNLOADING_COMPLETED -> NO_SHOW | CANCELLED
    private String status;

    private String cancelOrRescheduleReason;

    // Customer-specific requirements (e.g., forkliftRequired, coldChainPreCool, palletCount)
    private Map<String, Object> customAttributes;
}