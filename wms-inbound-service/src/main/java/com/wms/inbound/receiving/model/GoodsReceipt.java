package com.wms.inbound.receiving.model;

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
@Document(collection = "goods_receipts")
@CompoundIndex(name = "idx_tenant_wh_grn", def = "{'tenantId': 1, 'warehouseId': 1, 'grnNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_grn_asn", def = "{'tenantId': 1, 'warehouseId': 1, 'asnNumber': 1}")
public class GoodsReceipt extends TenantAwareDocument {

    @NotBlank
    private String grnNumber;                  // e.g., GRN-2026-0701

    @NotBlank
    private String receiptType;                // ASN_RECEIPT | PO_DIRECT_RECEIPT | BLIND_RECEIPT

    // Upstream references (Modules 02, 03, 04, 05)
    private String asnNumber;
    private String poNumber;
    private String appointmentNumber;
    private String gateEntryNumber;
    private String dockDoorCode;

    private String supplierCode;
    private String ownerCustomerCode;          // Sub-customer/brand owner inside a shared 3PL warehouse

    @NotBlank
    private String receivedByOperatorId;

    private Instant receivedAt;

    // POSTED | QC_PENDING | READY_FOR_PUTAWAY | COMPLETED
    private String status;

    @Valid
    @NotEmpty
    private List<GoodsReceiptLine> lines;

    private Map<String, Object> customAttributes;
}