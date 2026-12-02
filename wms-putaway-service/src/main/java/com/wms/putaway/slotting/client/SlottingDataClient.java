package com.wms.putaway.slotting.client;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
public class SlottingDataClient {

    public static class SnapshotRow extends LinkedHashMap<String, Object> {
    }

    private final RestClient catalogClient;
    private final RestClient inventoryClient;
    private final RestClient pickingClient;

    public SlottingDataClient(
            @Qualifier("slottingCatalogClient") RestClient catalogClient,
            @Qualifier("slottingInventoryClient") RestClient inventoryClient,
            @Qualifier("slottingPickingClient") RestClient pickingClient) {
        this.catalogClient = catalogClient;
        this.inventoryClient = inventoryClient;
        this.pickingClient = pickingClient;
    }

    public List<SnapshotRow> fetchStorageLocations(String tenantId, String warehouseId) {
        return fetchList(catalogClient, "/api/v1/catalog/locations?warehouseId=" + warehouseId,
                tenantId, warehouseId, "catalog-locations");
    }

    public List<SnapshotRow> fetchInventoryBalances(String tenantId, String warehouseId) {
        return fetchList(inventoryClient, "/api/v1/inventory/balances",
                tenantId, warehouseId, "inventory-balances");
    }

    public List<SnapshotRow> fetchCompletedPickTasks(String tenantId, String warehouseId) {
        return fetchList(pickingClient, "/api/v1/picking/tasks?status=COMPLETED",
                tenantId, warehouseId, "completed-pick-tasks");
    }

    /**
     * Executes an immediate bin-to-bin / zone-to-zone stock transfer in Module 27 (wms-inventory-service).
     */
    @SuppressWarnings("unchecked")
    public String executeImmediateStockTransfer(
            String tenantId,
            String warehouseId,
            String operatorId,
            String skuCode,
            String uom,
            String sourceLocationCode,
            String sourceLpn,
            String lotNumber,
            String destinationLocationCode,
            double quantity) {

        Map<String, Object> line = new LinkedHashMap<>();
        line.put("lineNumber", 1);
        line.put("skuCode", skuCode);
        line.put("uom", uom != null && !uom.isBlank() ? uom : "EACH");
        line.put("sourceLocationCode", sourceLocationCode);
        line.put("sourceLpn", sourceLpn);
        line.put("lotNumber", lotNumber != null && !lotNumber.isBlank() ? lotNumber : "NONE");
        line.put("destinationLocationCode", destinationLocationCode);
        line.put("requestedQty", quantity);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("transferType", "ZONE_TO_ZONE");
        payload.put("reasonCode", "SLOTTING_OPTIMIZATION");
        payload.put("executeImmediately", true);
        payload.put("requestedByOperatorId", operatorId);
        payload.put("lines", List.of(line));

        Map<String, Object> response = inventoryClient.post()
                .uri("/api/v1/inventory/transfers")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Tenant-Id", tenantId)
                .header("X-Warehouse-Id", warehouseId)
                .body(payload)
                .retrieve()
                .body(Map.class);

        if (response != null && response.get("data") instanceof Map<?, ?> dataMap) {
            Object trfNo = dataMap.get("transferNumber");
            if (trfNo != null) {
                return String.valueOf(trfNo);
            }
        }
        return "TRF-SLOTTING-EXECUTED";
    }

    @SuppressWarnings("unchecked")
    private List<SnapshotRow> fetchList(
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
            log.warn("Slotting snapshot fallback for {} (tenant={} wh={}): {}",
                    label, tenantId, warehouseId, ex.getMessage());
        }
        return List.of();
    }

    /**
     * Fetches SKU physical dimensions, weight, and item/storage type from wms-catalog-service (Module 03)
     * so SuggestedLocationEngineService can size and match incoming putaway units automatically.
     */
    @SuppressWarnings("unchecked")
    public SnapshotRow fetchSkuMetadata(String tenantId, String warehouseId, String skuCode) {
        try {
            Map<String, Object> response = catalogClient.get()
                    .uri("/api/v1/catalog/items/{skuCode}", skuCode.trim())
                    .header("X-Tenant-Id", tenantId)
                    .header("X-Warehouse-Id", warehouseId)
                    .retrieve()
                    .body(Map.class);

            if (response != null && response.get("data") instanceof Map<?, ?> dataMap) {
                SnapshotRow row = new SnapshotRow();
                dataMap.forEach((k, v) -> row.put(String.valueOf(k), v));
                return row;
            }
        } catch (Exception ex) {
            log.debug("Catalog SKU lookup fallback for sku={} (tenant={} wh={}): {}",
                    skuCode, tenantId, warehouseId, ex.getMessage());
        }
        return new SnapshotRow();
    }
}