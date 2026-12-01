package com.wms.inventory.transfer.model;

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
@Document(collection = "stock_transfer_orders")
@CompoundIndex(name = "idx_tenant_trf_no", def = "{'tenantId': 1, 'transferNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_src_wh_status", def = "{'tenantId': 1, 'sourceWarehouseId': 1, 'status': 1}")
@CompoundIndex(name = "idx_tenant_dest_wh_status", def = "{'tenantId': 1, 'destinationWarehouseId': 1, 'status': 1}")
public class StockTransferOrder extends TenantAwareDocument {

    @NotBlank
    private String transferNumber;             // e.g., TRF-2026-0001

    // BIN_TO_BIN | ZONE_TO_ZONE | INTER_WAREHOUSE | LPN_SPLIT_MERGE
    @NotBlank
    private String transferType;

    private String ownerCustomerCode;          // Sub-customer/brand owner inside a shared 3PL warehouse

    // Origin & Destination Warehouse IDs (identical for intra-warehouse; distinct for INTER_WAREHOUSE)
    @NotBlank
    private String sourceWarehouseId;

    @NotBlank
    private String destinationWarehouseId;

    private String priority;                   // URGENT | HIGH | NORMAL
    private String reasonCode;                 // SLOTTING_OPTIMIZATION | COLD_CHAIN_RELOCATION | INTER_SITE_BALANCING | LPN_CONSOLIDATION

    // Inter-Warehouse Transport & Gate Metadata
    private String carrierCode;
    private String vehicleNumber;
    private String driverName;
    private String waybillOrEwayBillNumber;
    private String sealNumber;
    private boolean requireDestinationQc = false;

    // Quantity Rollup Metrics
    private Integer totalLines = 0;
    private Double totalRequestedQty = 0.0;
    private Double totalDispatchedQty = 0.0;
    private Double totalReceivedGoodQty = 0.0;
    private Double totalReceivedDamagedQty = 0.0;

    // Execution & Audit Trail
    private String requestedByOperatorId;
    private String assignedOperatorId;
    private String dispatchedByOperatorId;
    private Instant dispatchedAt;
    private String receivedByOperatorId;
    private Instant completedAt;

    // CREATED -> IN_TRANSIT -> COMPLETED | COMPLETED_WITH_DISCREPANCY | CANCELLED
    private String status;

    private String cancelReason;

    @Valid
    @NotEmpty
    private List<StockTransferLine> lines;

    private Map<String, Object> customAttributes;
}