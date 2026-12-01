package com.wms.inventory.stock.messaging;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wms.common.idempotency.IdempotencyService;
import com.wms.common.tenant.TenantContext;
import com.wms.inventory.stock.dto.StockMovementRequest;
import com.wms.inventory.stock.service.InventoryManagementService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class InventoryDomainEventConsumer {

    private final InventoryManagementService inventoryService;
    private final IdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;

    @KafkaListener(
            topics = {"wms.inbound.events", "wms.inventory.movements", "wms.outbound.shipping"},
            groupId = "wms-inventory-service-group"
    )
    public void onDomainEvent(
            @Payload String rawPayload,
            @Header(name = "eventId", required = false) String headerEventId,
            @Header(name = "tenantId", required = false) String headerTenantId,
            @Header(name = "eventType", required = false) String headerEventType) {
        try {
            Map<String, Object> payload = objectMapper.readValue(rawPayload, new TypeReference<>() {});
            String eventType = headerEventType != null
                    ? headerEventType
                    : String.valueOf(payload.getOrDefault("eventType", ""));

            if (!isHandledEvent(eventType)) {
                return;
            }

            String tenantId = headerTenantId != null
                    ? headerTenantId
                    : String.valueOf(payload.get("tenantId"));
            String warehouseId = String.valueOf(payload.get("warehouseId"));
            String eventId = headerEventId != null
                    ? headerEventId
                    : "inv:" + eventType + ":" + rawPayload.hashCode();

            if (!idempotencyService.tryAcquireEvent(tenantId, eventId)) {
                log.info("Duplicate inventory event skipped tenant={} eventId={} type={}", tenantId, eventId, eventType);
                return;
            }

            TenantContext.setTenantId(tenantId);
            TenantContext.setWarehouseId(warehouseId);

            switch (eventType.toUpperCase()) {
                case "RECEIPT_QC_REQUIRED" -> handleInboundLine(payload, "QC_HOLD");
                case "PUTAWAY_ELIGIBLE" -> {
                    if (!payload.containsKey("inspectionNumber")) {
                        handleInboundLine(payload, String.valueOf(payload.getOrDefault("dispositionStatus", "READY_FOR_PUTAWAY")));
                    }
                }
                case "QC_COMPLETED" -> handleQcCompleted(payload);
                case "YARN_ISSUED" -> handleYarnIssued(payload);
                case "PUTAWAY_COMPLETED" -> handleStockMovement(payload, "PUTAWAY");
                case "REPLENISHMENT_COMPLETED" -> handleStockMovement(payload, "REPLENISHMENT");
                case "SHIPMENT_DISPATCHED" -> handleShipmentDispatched(payload);
                default -> { }
            }

        } catch (Exception ex) {
            log.error("Failed processing inventory event: {}", ex.getMessage(), ex);
            throw new IllegalStateException("Inventory event consumer failure", ex);
        } finally {
            TenantContext.clear();
        }
    }

    private boolean isHandledEvent(String eventType) {
        return switch (eventType.toUpperCase()) {
            case "RECEIPT_QC_REQUIRED", "PUTAWAY_ELIGIBLE", "QC_COMPLETED",
                 "YARN_ISSUED", "PUTAWAY_COMPLETED", "REPLENISHMENT_COMPLETED",
                 "SHIPMENT_DISPATCHED" -> true;
            default -> false;
        };
    }

    private void handleInboundLine(Map<String, Object> payload, String disposition) {
        String sourceDoc = payload.get("grnNumber") != null && !"null".equals(String.valueOf(payload.get("grnNumber")))
                ? String.valueOf(payload.get("grnNumber"))
                : String.valueOf(payload.getOrDefault("sourceDocument", "INBOUND"));
        String lpn = String.valueOf(payload.get("lpn"));
        String skuCode = String.valueOf(payload.get("skuCode"));
        String uom = String.valueOf(payload.getOrDefault("uom", "EACH"));
        double goodQty = Double.parseDouble(String.valueOf(payload.getOrDefault("goodQty", "0.0")));
        double damagedQty = Double.parseDouble(String.valueOf(payload.getOrDefault("damagedQty", "0.0")));
        String lotNumber = String.valueOf(payload.getOrDefault("lotNumber", "NONE"));
        String stagingLoc = String.valueOf(payload.getOrDefault("stagingLocationCode", "STAGE-IN-01"));

        inventoryService.bookInboundReceipt(
                "GRN_OR_ROLL", sourceDoc, stagingLoc, lpn, skuCode, uom,
                lotNumber, null, goodQty, damagedQty, disposition, "KAFKA_INBOUND_CONSUMER"
        );
    }

    private void handleQcCompleted(Map<String, Object> payload) {
        String inspectionNumber = String.valueOf(payload.get("inspectionNumber"));
        String lpn = String.valueOf(payload.get("lpn"));
        String skuCode = String.valueOf(payload.get("skuCode"));
        String lotNumber = String.valueOf(payload.getOrDefault("lotNumber", "NONE"));
        double acceptedQty = Double.parseDouble(String.valueOf(payload.getOrDefault("acceptedQty", "0.0")));
        double rejectedQty = Double.parseDouble(String.valueOf(payload.getOrDefault("rejectedQty", "0.0")));
        String quarantineLoc = String.valueOf(payload.getOrDefault("quarantineLocationCode", "ZONE-QUARANTINE-01"));

        inventoryService.applyQcOutcome(
                inspectionNumber, lpn, skuCode, lotNumber, acceptedQty, rejectedQty, quarantineLoc, "KAFKA_QC_CONSUMER"
        );
    }

    private void handleYarnIssued(Map<String, Object> payload) {
        String knittingOrder = String.valueOf(payload.get("knittingOrderNumber"));
        String skuCode = String.valueOf(payload.get("yarnSkuCode"));
        String sourceLpn = String.valueOf(payload.get("sourceLpn"));
        String sourceLoc = String.valueOf(payload.get("sourceLocationCode"));
        String lotNumber = String.valueOf(payload.getOrDefault("lotNumber", "NONE"));
        double issuedQty = Double.parseDouble(String.valueOf(payload.getOrDefault("issuedQtyKg", "0.0")));

        inventoryService.consumeStock(
                "YARN_ISSUE", knittingOrder, sourceLoc, sourceLpn, skuCode, lotNumber,
                issuedQty, false, "KAFKA_KNITTING_CONSUMER"
        );
    }

    private void handleStockMovement(Map<String, Object> payload, String movementType) {
        String targetLpn = payload.get("targetLpn") != null && !"null".equals(String.valueOf(payload.get("targetLpn")))
                ? String.valueOf(payload.get("targetLpn"))
                : null;

        StockMovementRequest moveReq = StockMovementRequest.builder()
                .movementType(movementType)
                .referenceDocumentType("PUTAWAY".equals(movementType) ? "PUTAWAY_TASK" : "REPLENISHMENT_TASK")
                .referenceDocumentNumber(String.valueOf(payload.get("taskNumber")))
                .skuCode(String.valueOf(payload.get("skuCode")))
                .uom(String.valueOf(payload.getOrDefault("uom", "EACH")))
                .lpn(String.valueOf(payload.get("lpn")))
                .targetLpn(targetLpn)
                .lotNumber(String.valueOf(payload.getOrDefault("lotNumber", "NONE")))
                .fromLocationCode(String.valueOf(payload.get("fromLocationCode")))
                .toLocationCode(String.valueOf(payload.get("toLocationCode")))
                .quantity(Double.parseDouble(String.valueOf(payload.getOrDefault("quantity", "0.0"))))
                .operatorId(String.valueOf(payload.getOrDefault("completedBy", "KAFKA_MOVEMENT_CONSUMER")))
                .build();

        inventoryService.moveStock(moveReq);
    }

    private void handleShipmentDispatched(Map<String, Object> payload) {
        String shipmentNumber = String.valueOf(payload.get("shipmentNumber"));
        if (payload.get("dispatchedHandlingUnitLpns") instanceof List<?> lpns) {
            for (Object lpnObj : lpns) {
                String lpn = String.valueOf(lpnObj);
                inventoryService.queryBalances(null, null, lpn).stream()
                        .filter(b -> b.getReservedQty() != null && b.getReservedQty() > 0.0)
                        .forEach(bal -> inventoryService.consumeStock(
                                "SHIPMENT", shipmentNumber, bal.getLocationCode(), bal.getLpn(),
                                bal.getSkuCode(), bal.getLotNumber(), bal.getReservedQty(),
                                true, "KAFKA_DISPATCH_CONSUMER"
                        ));
            }
        }
    }
}