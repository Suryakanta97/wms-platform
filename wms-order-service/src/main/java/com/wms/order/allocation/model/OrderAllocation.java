package com.wms.order.allocation.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.time.LocalDate;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "order_allocations")
@CompoundIndex(name = "idx_tenant_wh_alloc_no", def = "{'tenantId': 1, 'warehouseId': 1, 'allocationNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_alloc_order", def = "{'tenantId': 1, 'warehouseId': 1, 'orderNumber': 1, 'status': 1}")
public class OrderAllocation extends TenantAwareDocument {

    @NotBlank
    private String allocationNumber;           // e.g., ALC-2026-8A12F09B

    @NotBlank
    private String orderNumber;

    @NotNull
    private Integer lineNumber;

    private String customerCode;
    private String ownerCustomerCode;

    @NotBlank
    private String skuCode;

    @NotBlank
    private String uom;

    // Reserved Stock Coordinates in wms-inventory-service
    @NotBlank
    private String locationCode;               // e.g., ZONE_PICK_01-A01-R01-B01

    @NotBlank
    private String lpn;                        // e.g., KNO-2026-0101-R001

    private String lotNumber;
    private LocalDate expiryDate;

    @NotNull
    @Positive
    private Double allocatedQty;

    private Double pickedQty = 0.0;

    // Strategy & Rule Audit Trail
    private String allocationStrategy;         // FEFO | FIFO | LIFO
    private String appliedRuleName;

    // RESERVED -> RELEASED_TO_PICK -> PICKED -> CANCELLED
    private String status;

    private Instant allocatedAt;
    private Instant releasedAt;
}