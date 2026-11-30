package com.wms.inbound.receiving.dto;

import com.wms.inbound.receiving.model.GoodsReceiptLine;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
public class ReceiveGoodsRequest {

    @NotBlank
    private String grnNumber;

    // ASN_RECEIPT (default) | PO_DIRECT_RECEIPT | BLIND_RECEIPT
    private String receiptType = "ASN_RECEIPT";

    private String asnNumber;
    private String poNumber;
    private String appointmentNumber;
    private String gateEntryNumber;
    private String dockDoorCode;

    private String supplierCode;
    private String ownerCustomerCode;

    @NotBlank
    private String operatorId;

    @Valid
    @NotEmpty
    private List<GoodsReceiptLine> lines;

    private Map<String, Object> customAttributes;
}