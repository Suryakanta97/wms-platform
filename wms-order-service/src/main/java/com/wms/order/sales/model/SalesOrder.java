package com.wms.order.sales.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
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
@Document(collection = "sales_orders")
@CompoundIndex(name = "idx_tenant_wh_order_no", def = "{'tenantId': 1, 'warehouseId': 1, 'orderNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_order_status_prio", def = "{'tenantId': 1, 'warehouseId': 1, 'status': 1, 'priority': 1, 'slaCutoffAt': 1}")
@CompoundIndex(name = "idx_tenant_wh_order_wave", def = "{'tenantId': 1, 'warehouseId': 1, 'waveId': 1}")
public class SalesOrder extends TenantAwareDocument {

    @NotBlank
    private String orderNumber;                // e.g., SO-2026-3001

    private String externalErpOrderId;         // SAP / Shopify / NetSuite reference ID

    @NotBlank
    private String orderType;                  // B2B_WHOLESALE | B2C_ECOMMERCE | TEXTILE_ROLL_DISPATCH | STO_TRANSFER

    // End-customer / consignee details (references BusinessPartner CUSTOMER)
    @NotBlank
    private String customerCode;

    private String customerName;

    // Optional sub-customer/brand owner inside a shared 3PL warehouse
    private String ownerCustomerCode;

    // Priority & SLA Cutoff
    @NotBlank
    private String priority;                   // SAME_DAY | URGENT | HIGH | NORMAL

    private Instant requestedDeliveryAt;
    private Instant slaCutoffAt;

    // Shipping & Routing Requirements (feeds Modules 19, 20, 21, 23)
    private String carrierCode;                // e.g., BLUEDART | DELHIVERY | VRL_LOGISTICS | DHL
    private String shippingServiceLevel;       // EXPRESS | STANDARD | LTL | FTL | COLD_CHAIN
    private String routeCode;                  // e.g., ROUTE-SOUTH-BLR-01
    private String assignedStagingDockCode;    // Populated during Module 14 Wave / Module 20 Staging
    private String incoterms;                  // EXW | FOB | CIF | DDP

    @Valid
    @NotNull
    private ShippingAddress shippingAddress;

    // Fulfillment & Backorder Rules (Customer-configurable per order)
    private boolean allowPartialShipment = true;
    private boolean allowBackorder = true;
    private String allocationStrategyOverride; // Optional override: FEFO | FIFO | LIFO (else Drools Rules Engine decides)

    // Downstream Execution References
    private String waveId;                     // Populated by Module 14 Wave Management
    private String loadId;                     // Populated by Module 21 Truck / Load Management
    private String shipmentNumber;             // Populated by Module 23 Shipment Release

    private String currency;
    private Double totalOrderValue;

    // CREATED -> READY_FOR_ALLOCATION -> PARTIALLY_ALLOCATED | ALLOCATED | BACKORDERED -> WAVED -> PICKING -> PACKED -> SHIPPED | ON_HOLD | CANCELLED
    private String status;

    private String holdReason;
    private String cancelReason;
    private Instant releasedAt;
    private Instant shippedAt;

    @Valid
    @NotEmpty
    private List<SalesOrderLine> lines;

    // Customer-specific metadata (e.g., poReference, giftMessage, customsInvoiceNo, packingInstructions)
    private Map<String, Object> customAttributes;
}