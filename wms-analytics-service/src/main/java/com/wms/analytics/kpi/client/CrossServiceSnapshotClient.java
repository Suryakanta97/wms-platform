package com.wms.analytics.kpi.client;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
public class CrossServiceSnapshotClient {

    public static class SnapshotRow extends LinkedHashMap<String, Object> {
    }

    private final RestClient catalogRestClient;
    private final RestClient inboundRestClient;
    private final RestClient inventoryRestClient;
    private final RestClient putawayRestClient;
    private final RestClient orderRestClient;
    private final RestClient pickingRestClient;
    private final RestClient shippingRestClient;

    public CrossServiceSnapshotClient(
            @Qualifier("catalogRestClient") RestClient catalogRestClient,
            @Qualifier("inboundRestClient") RestClient inboundRestClient,
            @Qualifier("inventoryRestClient") RestClient inventoryRestClient,
            @Qualifier("putawayRestClient") RestClient putawayRestClient,
            @Qualifier("orderRestClient") RestClient orderRestClient,
            @Qualifier("pickingRestClient") RestClient pickingRestClient,
            @Qualifier("shippingRestClient") RestClient shippingRestClient) {
        this.catalogRestClient = catalogRestClient;
        this.inboundRestClient = inboundRestClient;
        this.inventoryRestClient = inventoryRestClient;
        this.putawayRestClient = putawayRestClient;
        this.orderRestClient = orderRestClient;
        this.pickingRestClient = pickingRestClient;
        this.shippingRestClient = shippingRestClient;
    }

    public List<SnapshotRow> fetchLocations(String tenantId, String warehouseId) {
        return fetchDataList(catalogRestClient, "/api/v1/catalog/locations?warehouseId=" + warehouseId, tenantId, warehouseId, "catalog-locations");
    }

    public List<SnapshotRow> fetchInventoryBalances(String tenantId, String warehouseId) {
        return fetchDataList(inventoryRestClient, "/api/v1/inventory/balances", tenantId, warehouseId, "inventory-balances");
    }

    public List<SnapshotRow> fetchCycleCounts(String tenantId, String warehouseId) {
        return fetchDataList(inventoryRestClient, "/api/v1/inventory/cycle-counts", tenantId, warehouseId, "cycle-counts");
    }

    public List<SnapshotRow> fetchPutawayTasks(String tenantId, String warehouseId) {
        return fetchDataList(putawayRestClient, "/api/v1/putaway/tasks", tenantId, warehouseId, "putaway-tasks");
    }

    public List<SnapshotRow> fetchReplenishmentTasks(String tenantId, String warehouseId) {
        return fetchDataList(putawayRestClient, "/api/v1/putaway/replenishment/tasks", tenantId, warehouseId, "replenishment-tasks");
    }

    public List<SnapshotRow> fetchSalesOrders(String tenantId, String warehouseId) {
        return fetchDataList(orderRestClient, "/api/v1/orders", tenantId, warehouseId, "sales-orders");
    }

    public List<SnapshotRow> fetchPickWaves(String tenantId, String warehouseId) {
        return fetchDataList(orderRestClient, "/api/v1/orders/waves", tenantId, warehouseId, "pick-waves");
    }

    public List<SnapshotRow> fetchPickTasks(String tenantId, String warehouseId) {
        return fetchDataList(pickingRestClient, "/api/v1/picking/tasks", tenantId, warehouseId, "pick-tasks");
    }

    public List<SnapshotRow> fetchPackSessions(String tenantId, String warehouseId) {
        return fetchDataList(pickingRestClient, "/api/v1/picking/packing/sessions", tenantId, warehouseId, "pack-sessions");
    }

    public List<SnapshotRow> fetchStagingManifests(String tenantId, String warehouseId) {
        return fetchDataList(shippingRestClient, "/api/v1/shipping/staging/manifests", tenantId, warehouseId, "staging-manifests");
    }

    public List<SnapshotRow> fetchTruckLoads(String tenantId, String warehouseId) {
        return fetchDataList(shippingRestClient, "/api/v1/shipping/loads", tenantId, warehouseId, "truck-loads");
    }

    public List<SnapshotRow> fetchDispatches(String tenantId, String warehouseId) {
        return fetchDataList(shippingRestClient, "/api/v1/shipping/dispatches", tenantId, warehouseId, "shipment-dispatches");
    }

    public List<SnapshotRow> fetchRmas(String tenantId, String warehouseId) {
        return fetchDataList(inboundRestClient, "/api/v1/inbound/returns/rmas", tenantId, warehouseId, "rmas");
    }

    @SuppressWarnings("unchecked")
    private List<SnapshotRow> fetchDataList(
            RestClient client, String uri, String tenantId, String warehouseId, String label) {
        try {
            Map<String, Object> response = client.get()
                    .uri(uri)
                    .header("X-Tenant-Id", tenantId)
                    .header("X-Warehouse-Id", warehouseId)
                    .retrieve()
                    .body(Map.class);

            if (response != null && response.get("data") instanceof List<?> rawList) {
                List<SnapshotRow> rows = new ArrayList<>();
                for (Object item : rawList) {
                    if (item instanceof Map<?, ?> mapItem) {
                        SnapshotRow row = new SnapshotRow();
                        mapItem.forEach((k, v) -> row.put(String.valueOf(k), v));
                        rows.add(row);
                    }
                }
                return rows;
            }
        } catch (Exception ex) {
            log.warn("Analytics snapshot fallback for {} (tenant={} wh={}): {}",
                    label, tenantId, warehouseId, ex.getMessage());
        }
        return List.of();
    }
}