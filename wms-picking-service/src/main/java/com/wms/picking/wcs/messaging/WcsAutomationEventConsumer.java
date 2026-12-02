package com.wms.picking.wcs.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wms.common.idempotency.IdempotencyService;
import com.wms.common.tenant.TenantContext;
import com.wms.picking.wcs.dto.DispatchWcsMissionRequest;
import com.wms.picking.wcs.service.WcsIntegrationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class WcsAutomationEventConsumer {

    private final WcsIntegrationService wcsService;
    private final IdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;

    @SuppressWarnings("unchecked")
    @KafkaListener(
            topics = {"wms.outbound.picking", "wms.putaway.tasks"},
            groupId = "wms-picking-wcs-group"
    )
    public void onAutomationTaskEvent(
            @Payload String rawPayload,
            @Header(name = "eventId", required = false) String headerEventId,
            @Header(name = "tenantId", required = false) String headerTenantId,
            @Header(name = "eventType", required = false) String headerEventType) {
        try {
            Map<String, Object> payload = objectMapper.readValue(rawPayload, Map.class);
            String eventType = headerEventType != null
                    ? headerEventType
                    : String.valueOf(payload.getOrDefault("eventType", ""));

            if (!"PICK_TASK_CREATED".equalsIgnoreCase(eventType)
                    && !"PUTAWAY_TASK_CREATED".equalsIgnoreCase(eventType)) {
                return;
            }

            String zoneCode = payload.get("zoneCode") != null ? String.valueOf(payload.get("zoneCode")) : "";
            String targetLoc = payload.get("targetLocationCode") != null
                    ? String.valueOf(payload.get("targetLocationCode"))
                    : "";

            // Only auto-dispatch AMR pod missions when task targets a Goods-to-Person / Automated zone
            boolean isAutomatedZone = zoneCode.toUpperCase().contains("G2P")
                    || zoneCode.toUpperCase().contains("AMR")
                    || targetLoc.toUpperCase().contains("G2P");
            if (!isAutomatedZone) {
                return;
            }

            String tenantId = headerTenantId != null
                    ? headerTenantId
                    : String.valueOf(payload.get("tenantId"));
            String warehouseId = String.valueOf(payload.get("warehouseId"));
            String refNo = String.valueOf(payload.getOrDefault("pickTaskNumber",
                    payload.getOrDefault("taskNumber", rawPayload.hashCode())));
            String eventId = headerEventId != null
                    ? "wcs:" + headerEventId
                    : "wcs:" + eventType + ":" + refNo;

            if (!idempotencyService.tryAcquireEvent(tenantId, eventId)) {
                return;
            }

            TenantContext.setTenantId(tenantId);
            TenantContext.setWarehouseId(warehouseId);

            if ("PICK_TASK_CREATED".equalsIgnoreCase(eventType)) {
                DispatchWcsMissionRequest msn = DispatchWcsMissionRequest.builder()
                        .missionType("G2P_POD_RETRIEVAL")
                        .priority(3)
                        .zoneCode(zoneCode)
                        .referenceDocumentType("PICK_TASK")
                        .referenceDocumentNumber(refNo)
                        .podOrToteLpn(String.valueOf(payload.getOrDefault("lpn", "")))
                        .skuCode(String.valueOf(payload.getOrDefault("skuCode", "")))
                        .sourceLocationNode(String.valueOf(payload.getOrDefault("locationCode", zoneCode)))
                        .destinationLocationNode("G2P-PICK-STN-01")
                        .targetStationCode("G2P-PICK-STN-01")
                        .build();
                wcsService.dispatchRobotMission(msn);
            } else {
                DispatchWcsMissionRequest msn = DispatchWcsMissionRequest.builder()
                        .missionType("PUTAWAY_POD_SHUTTLE")
                        .priority(5)
                        .zoneCode(zoneCode)
                        .referenceDocumentType("PUTAWAY_TASK")
                        .referenceDocumentNumber(refNo)
                        .podOrToteLpn(String.valueOf(payload.getOrDefault("lpn", "")))
                        .skuCode(String.valueOf(payload.getOrDefault("skuCode", "")))
                        .sourceLocationNode(String.valueOf(payload.getOrDefault("stagingLocationCode", "STAGE-IN-01")))
                        .destinationLocationNode(targetLoc)
                        .build();
                wcsService.dispatchRobotMission(msn);
            }
        } catch (Exception ex) {
            log.warn("WCS auto-mission dispatch skipped: {}", ex.getMessage());
        } finally {
            TenantContext.clear();
        }
    }
}