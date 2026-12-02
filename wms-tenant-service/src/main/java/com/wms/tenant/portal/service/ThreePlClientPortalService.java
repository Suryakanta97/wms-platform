package com.wms.tenant.portal.service;

import com.wms.common.tenant.TenantContext;
import com.wms.tenant.portal.dto.ClientPortalSummaryDto;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@Service
public class ThreePlClientPortalService {

    public static class PortalRow extends LinkedHashMap<String, Object> {
    }

    private final RestClient inventoryClient;
    private final RestClient orderClient;
    private final RestClient shippingClient;
    private final RestClient analyticsClient;

    public ThreePlClientPortalService(
            @Qualifier("portalInventoryClient") RestClient inventoryClient,
            @Qualifier("portalOrderClient") RestClient orderClient,
            @Qualifier("portalShippingClient") RestClient shippingClient,
            @Qualifier("portalAnalyticsClient") RestClient analyticsClient) {
        this.inventoryClient = inventoryClient;
        this.orderClient = orderClient;
        this.shippingClient = shippingClient;
        this.analyticsClient = analyticsClient;
    }

    public ClientPortalSummaryDto getClientPortalSummary(String ownerCustomerCode) {
        String tenantId = requireTenantId();
        String warehouseId = requireWarehouseId();

        List<PortalRow> balances = getScopedInventory(ownerCustomerCode, null);
        double onHand = 0.0;
        double available = 0.0;
        double reserved = 0.0;
        double blocked = 0.0;
        Set<String> activeSkus = new HashSet<>();

        for (PortalRow bal : balances) {
            double oh = parseDouble(bal.get("onHandQty"));
            onHand += oh;
            available += parseDouble(bal.get("availableQty"));
            reserved += parseDouble(bal.get("reservedQty"));
            blocked += parseDouble(bal.get("blockedQty"));
            if (oh > 0.0) {
                activeSkus.add(str(bal.get("skuCode")));
            }
        }

        List<PortalRow> orders = getScopedOrders(ownerCustomerCode, null);
        int totalOrders = 0;
        int openOrders = 0;
        int shippedOrders = 0;

        for (PortalRow ord : orders) {
            String st = str(ord.get("status")).toUpperCase();
            if ("CANCELLED".equals(st)) {
                continue;
            }
            totalOrders++;
            if ("SHIPPED".equals(st)) {
                shippedOrders++;
            } else {
                openOrders++;
            }
        }

        List<PortalRow> trackings = getScopedShipments(ownerCustomerCode);
        int inTransitCount = (int) trackings.stream()
                .filter(t -> !"DELIVERED".equalsIgnoreCase(str(t.get("currentStatus"))))
                .count();

        List<PortalRow> invoices = getScopedInvoices(ownerCustomerCode);
        int openInvoices = 0;
        double openBalance = 0.0;
        String currency = "INR";

        for (PortalRow inv : invoices) {
            String st = str(inv.get("status")).toUpperCase();
            if (!str(inv.get("currency")).isBlank()) {
                currency = str(inv.get("currency"));
            }
            if ("ISSUED".equals(st) || "DRAFT".equals(st)) {
                openInvoices++;
                openBalance += parseDouble(inv.get("grandTotalAmount"));
            }
        }

        return ClientPortalSummaryDto.builder()
                .tenantId(tenantId)
                .warehouseId(warehouseId)
                .ownerCustomerCode(ownerCustomerCode != null && !ownerCustomerCode.isBlank() ? ownerCustomerCode : "ALL_OWNERS")
                .generatedAt(Instant.now())
                .totalOnHandUnits(round3(onHand))
                .totalAvailableUnits(round3(available))
                .totalReservedUnits(round3(reserved))
                .totalBlockedUnits(round3(blocked))
                .activeSkuCount(activeSkus.size())
                .totalOrdersCount(totalOrders)
                .openOrdersCount(openOrders)
                .shippedOrdersCount(shippedOrders)
                .activeShipmentsInTransitCount(inTransitCount)
                .openInvoicesCount(openInvoices)
                .openInvoicesBalanceAmount(round2(openBalance))
                .currency(currency)
                .build();
    }

    public List<PortalRow> getScopedInventory(String ownerCustomerCode, String skuCode) {
        String tenantId = requireTenantId();
        String warehouseId = requireWarehouseId();

        return fetchList(inventoryClient, "/api/v1/inventory/balances", tenantId, warehouseId)
                .stream()
                .filter(row -> matchesOwner(row, ownerCustomerCode))
                .filter(row -> skuCode == null || skuCode.isBlank() || skuCode.trim().equalsIgnoreCase(str(row.get("skuCode"))))
                .toList();
    }

    public List<PortalRow> getScopedOrders(String ownerCustomerCode, String status) {
        String tenantId = requireTenantId();
        String warehouseId = requireWarehouseId();

        return fetchList(orderClient, "/api/v1/orders", tenantId, warehouseId)
                .stream()
                .filter(row -> matchesOwner(row, ownerCustomerCode))
                .filter(row -> status == null || status.isBlank() || status.trim().equalsIgnoreCase(str(row.get("status"))))
                .toList();
    }

    public List<PortalRow> getScopedShipments(String ownerCustomerCode) {
        String tenantId = requireTenantId();
        String warehouseId = requireWarehouseId();

        return fetchList(shippingClient, "/api/v1/shipping/edi/carriers/tracking", tenantId, warehouseId)
                .stream()
                .filter(row -> matchesOwner(row, ownerCustomerCode))
                .toList();
    }

    public List<PortalRow> getScopedInvoices(String ownerCustomerCode) {
        String tenantId = requireTenantId();
        String warehouseId = requireWarehouseId();

        return fetchList(analyticsClient, "/api/v1/analytics/billing/invoices", tenantId, warehouseId)
                .stream()
                .filter(row -> matchesOwner(row, ownerCustomerCode))
                .toList();
    }

    // --- Internal Helpers ---

    private boolean matchesOwner(PortalRow row, String requestedOwner) {
        if (requestedOwner == null || requestedOwner.isBlank() || "*".equals(requestedOwner.trim())) {
            return true;
        }
        String rowOwner = str(row.get("ownerCustomerCode"));
        if (rowOwner.isBlank()) {
            rowOwner = str(row.get("customerCode"));
        }
        return rowOwner.isBlank() || requestedOwner.trim().equalsIgnoreCase(rowOwner);
    }

    @SuppressWarnings("unchecked")
    private List<PortalRow> fetchList(RestClient client, String uri, String tenantId, String warehouseId) {
        try {
            Map<String, Object> response = client.get()
                    .uri(uri)
                    .header("X-Tenant-Id", tenantId)
                    .header("X-Warehouse-Id", warehouseId)
                    .retrieve()
                    .body(Map.class);

            if (response != null && response.get("data") instanceof List<?> rawList) {
                List<PortalRow> rows = new ArrayList<>();
                for (Object item : rawList) {
                    if (item instanceof Map<?, ?> mapItem) {
                        PortalRow row = new PortalRow();
                        mapItem.forEach((k, v) -> row.put(String.valueOf(k), v));
                        rows.add(row);
                    }
                }
                return rows;
            }
        } catch (Exception ex) {
            log.warn("3PL client portal snapshot fallback for {}: {}", uri, ex.getMessage());
        }
        return List.of();
    }

    private String str(Object val) {
        return (val != null && !"null".equalsIgnoreCase(String.valueOf(val))) ? String.valueOf(val).trim() : "";
    }

    private double parseDouble(Object val) {
        if (val == null || "null".equalsIgnoreCase(String.valueOf(val))) {
            return 0.0;
        }
        try {
            return Double.parseDouble(String.valueOf(val));
        } catch (NumberFormatException ex) {
            return 0.0;
        }
    }

    private double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private double round3(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }

    private String requireTenantId() {
        String tenantId = TenantContext.getTenantId();
        if (tenantId == null || tenantId.isBlank()) {
            throw new IllegalArgumentException("X-Tenant-Id header is required");
        }
        return tenantId;
    }

    private String requireWarehouseId() {
        String wh = TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) {
            throw new IllegalArgumentException("X-Warehouse-Id header is required");
        }
        return wh;
    }
}