package com.wms.analytics.billing.model;

import com.wms.common.model.TenantAwareDocument;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "chargeable_activity_records")
@CompoundIndex(name = "idx_tenant_wh_act_no", def = "{'tenantId': 1, 'warehouseId': 1, 'activityNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_act_billing", def = "{'tenantId': 1, 'warehouseId': 1, 'billingStatus': 1, 'activityDate': 1}")
@CompoundIndex(name = "idx_tenant_wh_act_dedup", def = "{'tenantId': 1, 'warehouseId': 1, 'sourceEventKey': 1}")
public class ChargeableActivityRecord extends TenantAwareDocument {

    private String activityNumber;             // e.g., CHG-2026-8F12A09B
    private String sourceEventKey;             // Idempotency key preventing duplicate billing for the same event/day

    private LocalDate activityDate;
    private Instant occurredAt;

    private String ownerCustomerCode;
    private String rateCardCode;

    // INBOUND_RECEIVING | QC_INSPECTION | PUTAWAY_HANDLING | STORAGE_DAILY |
    // ORDER_PROCESSING | PICKING_HANDLING | PACKING_CARTON | LABEL_PRINTING |
    // DISPATCH_LOAD | RMA_PROCESSING | VAS_SERVICE
    private String activityType;
    private String serviceSubCode;
    private String description;

    // Source Operational Document Reference (GRN, PickTask, Carton, Shipment, RMA, VAS Work Order)
    private String referenceDocumentType;
    private String referenceDocumentNumber;
    private String skuCode;
    private String lpn;

    // Rated Quantities & Financials
    private Double quantity;
    private String billingUom;
    private Double appliedUnitRate;
    private Double internalUnitCost;

    private Double grossChargeAmount;
    private Double internalTotalCost;
    private Double grossMarginAmount;
    private String currency = "INR";

    private String performedByOperatorId;

    // UNBILLED -> INVOICED -> WAIVED
    private String billingStatus = "UNBILLED";
    private String invoiceNumber;

    private Map<String, Object> metadata;
}