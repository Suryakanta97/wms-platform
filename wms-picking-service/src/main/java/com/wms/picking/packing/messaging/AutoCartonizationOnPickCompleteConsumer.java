package com.wms.picking.packing.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wms.common.idempotency.IdempotencyService;
import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class AutoCartonizationOnPickCompleteConsumer {

    private static final String OUTBOUND_PICKING_TOPIC = "wms.outbound.picking";

    private final MongoTemplate mongoTemplate;
    private final IdempotencyService idempotencyService;
    private final OutboxPublisher outboxPublisher;
    private final ObjectMapper objectMapper;

    @SuppressWarnings("unchecked")
    @KafkaListener(topics = "wms.outbound.picking", groupId = "wms-picking-auto-cartonize-group")
    public void onPickTaskCompleted(
            @Payload String rawPayload,
            @Header(name = "eventId", required = false) String headerEventId,
            @Header(name = "tenantId", required = false) String headerTenantId,
            @Header(name = "eventType", required = false) String headerEventType) {
        try {
            Map<String, Object> payload = objectMapper.readValue(rawPayload, Map.class);
            String eventType = headerEventType != null
                    ? headerEventType
                    : String.valueOf(payload.getOrDefault("eventType", ""));

            if (!"PICK_TASK_COMPLETED".equalsIgnoreCase(eventType)) {
                return;
            }

            String orderNumber = String.valueOf(payload.getOrDefault("orderNumber", ""));
            if (orderNumber.isBlank() || "null".equalsIgnoreCase(orderNumber)) {
                return;
            }

            String tenantId = headerTenantId != null
                    ? headerTenantId
                    : String.valueOf(payload.get("tenantId"));
            String warehouseId = String.valueOf(payload.get("warehouseId"));
            String eventId = headerEventId != null
                    ? "auto-carton:" + headerEventId
                    : "auto-carton:" + orderNumber + ":" + rawPayload.hashCode();

            if (!idempotencyService.tryAcquireEvent(tenantId, eventId)) {
                return;
            }

            TenantContext.setTenantId(tenantId);
            TenantContext.setWarehouseId(warehouseId);

            // Check if any open pick tasks remain for this order
            long remainingOpenPicks = mongoTemplate.count(
                    new Query(Criteria.where("tenantId").is(tenantId)
                            .and("warehouseId").is(warehouseId)
                            .and("orderNumber").is(orderNumber)
                            .and("status").nin("COMPLETED", "CANCELLED")),
                    "pick_tasks"
            );

            if (remainingOpenPicks > 0L) {
                return; // Wait until all pick lines for the order are picked
            }

            // Avoid duplicate cartonization session for the same order
            long existingPackSessions = mongoTemplate.count(
                    new Query(Criteria.where("tenantId").is(tenantId)
                            .and("warehouseId").is(warehouseId)
                            .and("orderNumber").is(orderNumber)),
                    "pack_sessions"
            );
            if (existingPackSessions > 0L) {
                return;
            }

            List<Document> completedPicks = mongoTemplate.find(
                    new Query(Criteria.where("tenantId").is(tenantId)
                            .and("warehouseId").is(warehouseId)
                            .and("orderNumber").is(orderNumber)
                            .and("status").is("COMPLETED")),
                    Document.class,
                    "pick_tasks"
            );

            double totalUnits = 0.0;
            List<Document> packedItems = new ArrayList<>();
            for (Document pk : completedPicks) {
                double pickedQty = pk.get("pickedQty") != null
                        ? Double.parseDouble(String.valueOf(pk.get("pickedQty")))
                        : Double.parseDouble(String.valueOf(pk.getOrDefault("targetQty", 1.0)));
                totalUnits += pickedQty;

                Document item = new Document();
                item.put("skuCode", pk.get("skuCode"));
                item.put("lotNumber", pk.get("lotNumber"));
                item.put("packedQty", pickedQty);
                packedItems.add(item);
            }

            String cartonLpn = "CTN-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
            String packSessionNo = "PCK-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
            String cartonType = totalUnits <= 5.0 ? "BOX_SMALL_40X30X20" : (totalUnits <= 20.0 ? "BOX_MED_60X40X40" : "PALLET_EURO_120X80");

            Document packSession = new Document();
            packSession.put("tenantId", tenantId);
            packSession.put("warehouseId", warehouseId);
            packSession.put("packSessionNumber", packSessionNo);
            packSession.put("orderNumber", orderNumber);
            packSession.put("packStationCode", "PACK-STN-01");
            packSession.put("cartonLpn", cartonLpn);
            packSession.put("recommendedCartonType", cartonType);
            packSession.put("totalPackedUnits", totalUnits);
            packSession.put("packedItems", packedItems);
            packSession.put("status", "CARTONIZED_AND_SEALED");
            packSession.put("createdAt", Instant.now());

            mongoTemplate.save(packSession, "pack_sessions");

            outboxPublisher.recordEvent(
                    tenantId,
                    "PackSession",
                    String.valueOf(packSession.get("_id")),
                    "CARTON_SEALED",
                    OUTBOUND_PICKING_TOPIC,
                    Map.ofEntries(
                            Map.entry("tenantId", tenantId),
                            Map.entry("warehouseId", warehouseId),
                            Map.entry("packSessionNumber", packSessionNo),
                            Map.entry("orderNumber", orderNumber),
                            Map.entry("cartonLpn", cartonLpn),
                            Map.entry("cartonType", cartonType),
                            Map.entry("totalPackedUnits", totalUnits)
                    )
            );
        } catch (Exception ex) {
            log.warn("Auto-cartonization listener skipped: {}", ex.getMessage());
        } finally {
            TenantContext.clear();
        }
    }
}