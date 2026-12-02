package com.wms.tenant.portal.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ClientPortalSummaryDto {

    private String tenantId;
    private String warehouseId;
    private String ownerCustomerCode;
    private Instant generatedAt;

    private double totalOnHandUnits;
    private double totalAvailableUnits;
    private double totalReservedUnits;
    private double totalBlockedUnits;
    private int activeSkuCount;

    private int totalOrdersCount;
    private int openOrdersCount;
    private int shippedOrdersCount;
    private int activeShipmentsInTransitCount;

    private int openInvoicesCount;
    private double openInvoicesBalanceAmount;
    private String currency;
}