package com.wms.inventory.transfer.dto;

import com.wms.inventory.transfer.model.StockTransferLine;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
public class CreateStockTransferRequest {

    // Optional; auto-generated as TRF-<UUID> if omitted
    private String transferNumber;

    // BIN_TO_BIN (default) | ZONE_TO_ZONE | INTER_WAREHOUSE | LPN_SPLIT_MERGE
    private String transferType = "BIN_TO_BIN";

    private String ownerCustomerCode;

    // Optional for intra-warehouse transfers (defaults to X-Warehouse-Id); required if different for INTER_WAREHOUSE
    private String destinationWarehouseId;

    private String priority = "NORMAL";
    private String reasonCode = "SLOTTING_OPTIMIZATION";

    // Optional Inter-Warehouse transport details
    private String carrierCode;
    private String vehicleNumber;
    private String driverName;
    private String waybillOrEwayBillNumber;
    private String sealNumber;
    private boolean requireDestinationQc = false;

    // When true for intra-warehouse transfers (BIN_TO_BIN / ZONE_TO_ZONE / LPN_SPLIT_MERGE),
    // immediately executes the inventory move without requiring a separate RF scan step
    private boolean executeImmediately = false;

    private String requestedByOperatorId = "OP_INV_01";
    private String assignedOperatorId;

    @Valid
    @NotEmpty
    private List<StockTransferLine> lines;

    private Map<String, Object> customAttributes;
}