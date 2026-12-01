package com.wms.shipping.edi.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "edi_partner_profiles")
@CompoundIndex(name = "idx_tenant_wh_partner_code", def = "{'tenantId': 1, 'warehouseId': 1, 'partnerCode': 1}", unique = true)
public class TradingPartnerCarrierProfile extends TenantAwareDocument {

    @NotBlank
    private String partnerCode;                // e.g., VRL_LOGISTICS, BLUEDART, RAYMOND_ERP, AMAZON_EDI

    @NotBlank
    private String partnerName;

    // CUSTOMER_ERP | CARRIER | RETAIL_BUYER | SUPPLIER
    @NotBlank
    private String partnerRole;

    private String ownerCustomerCode;          // Optional sub-customer/brand owner inside a shared 3PL warehouse

    // ANSI X12 Interchange Identifiers
    private String senderIsaQualifier = "ZZ";
    private String senderIsaId = "WMSPLATFORM01";
    private String receiverIsaQualifier = "ZZ";
    private String receiverIsaId;
    private String gsApplicationSenderCode = "WMSBLR";
    private String gsApplicationReceiverCode;

    // ANSI_X12_4010 | EDIFACT_D96A | JSON_WEBHOOK
    private String ediStandard = "ANSI_X12_4010";

    // KAFKA_OUTBOX | REST_WEBHOOK | SFTP_DROP | AS2
    private String transportProtocol = "KAFKA_OUTBOX";
    private String webhookEndpointUrl;
    private String apiKeyHeaderName = "X-Api-Key";
    private String apiKeyValue;

    // Automation Flags
    private boolean autoSendEdi856OnDispatch = true;
    private boolean autoSendEdi945OnDispatch = true;
    private boolean autoGenerateEdi997Ack = true;

    private boolean active = true;

    private Map<String, Object> customAttributes;
}