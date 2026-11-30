package com.wms.inventory.stock.model;

import com.wms.common.model.TenantAwareDocument;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "inventory_transactions")
@CompoundIndex(name = "idx_tenant_wh_txn_no", def = "{'tenantId': 1, 'warehouseId': 1, 'transactionNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_txn_sku", def = "{'tenantId': 1, 'warehouseId': 1, 'skuCode': 1, 'occurredAt': -1}")
public class InventoryTransaction extends TenantAwareDocument {

    private String transactionNumber;          // e.g., TXN-2026-8F91A2B3

    // RECEIPT | QC_RELEASE | QC_REJECT | PUTAWAY | REPLENISHMENT | TRANSFER | RESERVE | RELEASE_RESERVATION | BLOCK | UNBLOCK | YARN_ISSUE | ADJUSTMENT | CYCLE_COUNT | SHIPMENT
    private String transactionType;

    private String referenceDocumentType;      // GRN | QC_INSPECTION | PUTAWAY_TASK | KNITTING_ORDER | SALES_ORDER | TRANSFER
    private String referenceDocumentNumber;

    private String skuCode;
    private String uom;
    private String lpn;
    private String lotNumber;

    private String fromLocationCode;
    private String toLocationCode;

    private Double quantity;
    private String bucketAffected;             // AVAILABLE | RESERVED | BLOCKED | IN_TRANSIT

    private String reasonCode;
    private String performedBy;
    private Instant occurredAt;

    private Map<String, Object> metadata;
}