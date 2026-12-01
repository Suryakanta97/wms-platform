package com.wms.shipping.edi.model;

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
@Document(collection = "edi_transaction_envelopes")
@CompoundIndex(name = "idx_tenant_wh_edi_no", def = "{'tenantId': 1, 'warehouseId': 1, 'interchangeNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_edi_ref", def = "{'tenantId': 1, 'warehouseId': 1, 'referenceDocumentNumber': 1, 'transactionSetCode': 1}")
@CompoundIndex(name = "idx_tenant_wh_edi_status", def = "{'tenantId': 1, 'warehouseId': 1, 'direction': 1, 'transportStatus': 1}")
public class EdiTransactionEnvelope extends TenantAwareDocument {

    @NotBlank
    private String interchangeNumber;          // e.g., EDI-2026-8F12A09B

    private String isaControlNumber;           // 9-digit X12 ISA13 control number (e.g., 000001042)
    private String gsControlNumber;            // X12 GS06 group control number
    private String stControlNumber;            // 4-digit X12 ST02 transaction set control number

    // OUTBOUND | INBOUND
    @NotBlank
    private String direction;

    // 856 | 940 | 945 | 943 | 944 | 997 | CARRIER_MANIFEST
    @NotBlank
    private String transactionSetCode;

    private String transactionName;            // e.g., Advance Ship Notice (ASN), Warehouse Shipping Order
    private String partnerCode;
    private String ediStandard;                // ANSI_X12_4010 | JSON_WEBHOOK

    // Linked WMS Operational References
    private String referenceDocumentType;      // SHIPMENT_DISPATCH | SALES_ORDER | GRN | TRUCK_LOAD
    private String referenceDocumentNumber;
    private String bolNumber;
    private List<String> orderNumbers = new ArrayList<>();

    // Rendered ANSI X12 segment payload (ISA*...~GS*...~ST*...~SE*...~GE*...~IEA*...~)
    private String rawX12Payload;

    // Structured canonical JSON representation
    private Map<String, Object> canonicalPayload;

    // Functional Acknowledgment (EDI 997) Tracking
    // NOT_REQUIRED | PENDING | ACCEPTED | REJECTED
    private String ack997Status = "PENDING";
    private String ack997InterchangeNumber;
    private Instant acknowledgedAt;

    // GENERATED -> TRANSMITTED -> ACKNOWLEDGED -> PROCESSED | FAILED
    private String transportStatus;
    private String transmissionError;
    private Instant transmittedAt;
}