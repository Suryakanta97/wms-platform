package com.wms.shipping.dispatch.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "shipment_dispatches")
@CompoundIndex(name = "idx_tenant_wh_shp_no", def = "{'tenantId': 1, 'warehouseId': 1, 'shipmentNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_shp_load", def = "{'tenantId': 1, 'warehouseId': 1, 'loadNumber': 1}")
@CompoundIndex(name = "idx_tenant_wh_shp_status", def = "{'tenantId': 1, 'warehouseId': 1, 'status': 1}")
public class ShipmentDispatch extends TenantAwareDocument {

    @NotBlank
    private String shipmentNumber;             // e.g., SHP-2026-8F12A09B

    @NotBlank
    private String loadNumber;                 // Linked Module 21 TruckLoad

    private String verificationNumber;         // Linked Module 22 LoadingVerificationSession
    private String ownerCustomerCode;          // Sub-customer/brand owner inside a shared 3PL warehouse

    // Transport, Carrier & Regulatory Document Numbers
    private String carrierCode;
    private String transporterName;
    private String routeCode;
    private String outboundDockDoorCode;
    private String vehicleNumber;
    private String driverName;
    private String driverPhone;
    private String trailerSealNumber;

    private String bolNumber;                  // Bill of Lading number (e.g., BOL-2026-...)
    private String proNumber;                  // Carrier PRO / Master Airway Bill number
    private String eWayBillNumber;             // Tax / GST E-Way Bill or Customs Export reference
    private String commercialInvoiceNumber;
    private String gateOutPassNumber;          // Security Gate-Out pass issued upon release

    // Consolidated Shipment Totals
    private Integer totalOrders = 0;
    private Integer totalDispatchedUnits = 0;
    private Double totalDispatchedWeightKg = 0.0;

    private List<String> orderNumbers = new ArrayList<>();
    private List<String> dispatchedHandlingUnitLpns = new ArrayList<>();
    private List<DispatchedOrderSummary> orderSummaries = new ArrayList<>();
    private List<DispatchValidationCheck> validationChecks = new ArrayList<>();

    private String validatedByOperatorId;
    private Instant validatedAt;

    private String releasedByOperatorId;
    private Instant dispatchedAt;

    // PENDING_VALIDATION -> VALIDATED_READY -> HELD -> DISPATCHED | CANCELLED
    private String status;

    private String holdOrCancelReason;

    private Map<String, Object> customAttributes;
}