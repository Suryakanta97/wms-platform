package com.wms.analytics.billing.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "billing_rate_cards")
@CompoundIndex(name = "idx_tenant_wh_ratecard_no", def = "{'tenantId': 1, 'warehouseId': 1, 'rateCardCode': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_ratecard_owner", def = "{'tenantId': 1, 'warehouseId': 1, 'ownerCustomerCode': 1, 'status': 1}")
public class BillingRateCard extends TenantAwareDocument {

    @NotBlank
    private String rateCardCode;               // e.g., RC-TEXTILE-2026-STD

    @NotBlank
    private String rateCardName;

    // Optional sub-customer/brand owner inside a shared 3PL warehouse (null = default for entire tenant)
    private String ownerCustomerCode;
    private String ownerCustomerName;

    private String currency = "INR";
    private Double taxRatePct = 18.0;          // e.g., 18% GST

    // MONTHLY | BI_WEEKLY | WEEKLY
    private String billingCycle = "MONTHLY";
    private Integer paymentTermsDays = 30;

    // Optional Minimum Monthly Guarantee (MMG): if total monthly charges < MMG, a top-up line is added
    private Double minimumMonthlyGuarantee = 0.0;

    private LocalDate effectiveFrom;
    private LocalDate effectiveTo;

    // ACTIVE | INACTIVE | EXPIRED
    private String status = "ACTIVE";

    @Valid
    @NotEmpty
    private List<BillingRateRule> rateRules = new ArrayList<>();

    private Map<String, Object> customAttributes;
}