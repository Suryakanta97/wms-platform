package com.wms.inbound.asn.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "advance_shipping_notices")
@CompoundIndex(name = "idx_tenant_wh_asn", def = "{'tenantId': 1, 'warehouseId': 1, 'asnNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_asn_po", def = "{'tenantId': 1, 'warehouseId': 1, 'poNumber': 1}")
public class AdvanceShippingNotice extends TenantAwareDocument {

    @NotBlank
    private String asnNumber;                  // e.g., ASN-2026-8801

    @NotBlank
    private String asnType;                    // PO_LINKED | BLIND_ASN | INTER_WAREHOUSE_TRANSFER

    // Primary PO reference (line-level poNumber overrides this if a truck carries multiple POs)
    private String poNumber;

    @NotBlank
    private String supplierCode;

    private String supplierName;

    // Optional sub-customer/brand owner inside a shared 3PL warehouse
    private String ownerCustomerCode;

    // Carrier & Transport details (links to Module 04 Appointment & Module 05 Gate Entry)
    private String carrierCode;
    private String trackingNumber;
    private String vehicleNumber;
    private String containerOrSealNumber;
    private String appointmentId;
    private String gateEntryId;

    private Instant shippedAt;
    private Instant expectedArrivalAt;
    private Instant actualArrivalAt;

    // CREATED -> IN_TRANSIT -> ARRIVED_AT_GATE -> RECEIVING_IN_PROGRESS -> RECEIVED | CLOSED_WITH_VARIANCE | CANCELLED
    private String status;

    private String cancelReason;

    @Valid
    @NotEmpty
    private List<AsnLine> lines;

    private Map<String, Object> customAttributes;
}