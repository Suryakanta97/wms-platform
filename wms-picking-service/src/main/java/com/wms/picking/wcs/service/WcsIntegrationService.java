package com.wms.picking.wcs.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.picking.wcs.dto.ConveyorDivertRequest;
import com.wms.picking.wcs.dto.DispatchWcsMissionRequest;
import com.wms.picking.wcs.dto.RegisterWcsDeviceRequest;
import com.wms.picking.wcs.dto.TriggerLightWallRequest;
import com.wms.picking.wcs.dto.WcsMissionCallbackRequest;
import com.wms.picking.wcs.model.ConveyorDiverterLog;
import com.wms.picking.wcs.model.LightWallModuleCommand;
import com.wms.picking.wcs.model.WcsEquipmentDevice;
import com.wms.picking.wcs.model.WcsRobotMission;
import com.wms.picking.wcs.repository.ConveyorDiverterLogRepository;
import com.wms.picking.wcs.repository.LightWallModuleCommandRepository;
import com.wms.picking.wcs.repository.WcsEquipmentDeviceRepository;
import com.wms.picking.wcs.repository.WcsRobotMissionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class WcsIntegrationService {

    private static final String OUTBOUND_PICKING_TOPIC = "wms.outbound.picking";

    private final WcsEquipmentDeviceRepository deviceRepository;
    private final WcsRobotMissionRepository missionRepository;
    private final LightWallModuleCommandRepository lightWallRepository;
    private final ConveyorDiverterLogRepository conveyorRepository;
    private final OutboxPublisher outboxPublisher;

    // --- Automation Equipment & Fleet Management ---

    @Transactional
    public WcsEquipmentDevice registerDevice(RegisterWcsDeviceRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        String code = req.getDeviceCode().trim().toUpperCase();
        deviceRepository.findByTenantIdAndWarehouseIdAndDeviceCode(tenantId, warehouseId, code)
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("WCS equipment device already registered: " + code);
                });

        WcsEquipmentDevice dev = new WcsEquipmentDevice();
        dev.setTenantId(tenantId);
        dev.setWarehouseId(warehouseId);
        dev.setDeviceCode(code);
        dev.setDeviceName(req.getDeviceName().trim());
        dev.setDeviceCategory(req.getDeviceCategory().trim().toUpperCase());
        dev.setVendorName(req.getVendorName());
        dev.setModelNumber(req.getModelNumber());
        dev.setFirmwareVersion(req.getFirmwareVersion());
        dev.setZoneCode(req.getZoneCode());
        dev.setStationCode(req.getStationCode());
        dev.setCurrentLocationNode(req.getCurrentLocationNode());
        dev.setCoordinateX(req.getCoordinateX() != null ? req.getCoordinateX() : 0.0);
        dev.setCoordinateY(req.getCoordinateY() != null ? req.getCoordinateY() : 0.0);
        dev.setMaxPayloadKg(req.getMaxPayloadKg() != null ? req.getMaxPayloadKg() : 500.0);
        dev.setBatteryPct(req.getBatteryPct() != null ? req.getBatteryPct() : 100);
        dev.setLowBatteryThresholdPct(req.getLowBatteryThresholdPct() != null ? req.getLowBatteryThresholdPct() : 20);
        dev.setAssignedChargerNode(req.getAssignedChargerNode() != null ? req.getAssignedChargerNode() : "CHARGER-BAY-01");
        dev.setProtocolType(req.getProtocolType() != null ? req.getProtocolType().trim().toUpperCase() : "SIMULATED_WCS");
        dev.setEndpointUri(req.getEndpointUri());
        dev.setOperationalStatus("IDLE");
        dev.setLastHeartbeatAt(Instant.now());
        dev.setTotalMissionsCompleted(0L);
        dev.setActive(true);
        dev.setCustomAttributes(req.getCustomAttributes());

        return deviceRepository.save(dev);
    }

    @Transactional
    public WcsEquipmentDevice updateDeviceTelemetry(
            String deviceCode, String status, Integer batteryPct, String locationNode, Double coordX, Double coordY) {

        WcsEquipmentDevice dev = getDeviceByCode(deviceCode);
        if (status != null && !status.isBlank()) {
            dev.setOperationalStatus(status.trim().toUpperCase());
        }
        if (batteryPct != null) {
            dev.setBatteryPct(Math.max(0, Math.min(100, batteryPct)));
        }
        if (locationNode != null && !locationNode.isBlank()) {
            dev.setCurrentLocationNode(locationNode.trim());
        }
        if (coordX != null) {
            dev.setCoordinateX(coordX);
        }
        if (coordY != null) {
            dev.setCoordinateY(coordY);
        }
        dev.setLastHeartbeatAt(Instant.now());
        return deviceRepository.save(dev);
    }

    // --- AMR / AGV Robot Mission Dispatcher & Telemetry Callbacks ---

    @Transactional
    public WcsRobotMission dispatchRobotMission(DispatchWcsMissionRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        String missionType = req.getMissionType().trim().toUpperCase();
        String missionNumber = "MSN-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        Instant now = Instant.now();

        Optional<WcsEquipmentDevice> robotOpt = selectAvailableRobot(
                tenantId, warehouseId, req.getPreferredDeviceCode(), req.getZoneCode(), missionType);

        WcsRobotMission mission = new WcsRobotMission();
        mission.setTenantId(tenantId);
        mission.setWarehouseId(warehouseId);
        mission.setMissionNumber(missionNumber);
        mission.setMissionType(missionType);
        mission.setPriority(req.getPriority() != null ? req.getPriority() : 5);
        mission.setZoneCode(req.getZoneCode());
        mission.setReferenceDocumentType(req.getReferenceDocumentType());
        mission.setReferenceDocumentNumber(req.getReferenceDocumentNumber());
        mission.setPodOrToteLpn(req.getPodOrToteLpn());
        mission.setSkuCode(req.getSkuCode());
        mission.setTargetQuantity(req.getTargetQuantity());
        mission.setSourceLocationNode(req.getSourceLocationNode().trim());
        mission.setDestinationLocationNode(req.getDestinationLocationNode().trim());
        mission.setTargetStationCode(req.getTargetStationCode());
        mission.setEstimatedTravelDistanceMeters(
                req.getEstimatedTravelDistanceMeters() != null ? req.getEstimatedTravelDistanceMeters() : 24.0);
        mission.setQueuedAt(now);
        mission.setMetadata(req.getMetadata());

        if (robotOpt.isPresent()) {
            WcsEquipmentDevice robot = robotOpt.get();
            robot.setOperationalStatus("BUSY");
            robot.setActiveMissionNumber(missionNumber);
            robot.setLastHeartbeatAt(now);
            deviceRepository.save(robot);

            mission.setAssignedDeviceCode(robot.getDeviceCode());
            mission.setDispatchedAt(now);
            mission.setStatus("DISPATCHED");
        } else {
            mission.setStatus("QUEUED");
        }

        WcsRobotMission saved = missionRepository.save(mission);

        outboxPublisher.recordEvent(
                tenantId,
                "WcsRobotMission",
                saved.getId(),
                "WCS_MISSION_DISPATCHED",
                OUTBOUND_PICKING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("missionNumber", saved.getMissionNumber()),
                        Map.entry("missionType", saved.getMissionType()),
                        Map.entry("assignedDeviceCode", safeStr(saved.getAssignedDeviceCode(), "QUEUED_NO_IDLE_BOT")),
                        Map.entry("podOrToteLpn", safeStr(saved.getPodOrToteLpn(), "")),
                        Map.entry("sourceLocationNode", saved.getSourceLocationNode()),
                        Map.entry("destinationLocationNode", saved.getDestinationLocationNode()),
                        Map.entry("status", saved.getStatus())
                )
        );
        return saved;
    }

    /**
     * Processes real-time progress and completion callbacks from an AMR/AGV fleet controller.
     * Upon COMPLETED, frees the robot, updates its position/battery, and auto-triggers a
     * BATTERY_CHARGE_RETURN mission if batteryPct dropped below lowBatteryThresholdPct.
     */
    @Transactional
    public WcsRobotMission processMissionCallback(String missionNumber, WcsMissionCallbackRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        WcsRobotMission mission = getMissionByNumber(missionNumber);
        if ("COMPLETED".equals(mission.getStatus()) || "ABORTED_FAULT".equals(mission.getStatus())) {
            throw new IllegalStateException("Mission is already terminal with status: " + mission.getStatus());
        }

        WcsEquipmentDevice robot = getDeviceByCode(req.getDeviceCode());
        String eventStatus = req.getEventStatus().trim().toUpperCase();
        Instant now = Instant.now();

        if (req.getCurrentLocationNode() != null && !req.getCurrentLocationNode().isBlank()) {
            robot.setCurrentLocationNode(req.getCurrentLocationNode().trim());
        }
        if (req.getCoordinateX() != null) {
            robot.setCoordinateX(req.getCoordinateX());
        }
        if (req.getCoordinateY() != null) {
            robot.setCoordinateY(req.getCoordinateY());
        }
        if (req.getBatteryPct() != null) {
            robot.setBatteryPct(Math.max(0, Math.min(100, req.getBatteryPct())));
        }
        robot.setLastHeartbeatAt(now);

        switch (eventStatus) {
            case "IN_TRANSIT" -> mission.setStatus("IN_TRANSIT");
            case "ARRIVED_AT_STATION" -> {
                mission.setArrivedAtStationAt(now);
                mission.setStatus("ARRIVED_AT_STATION");
            }
            case "COMPLETED" -> {
                mission.setCompletedAt(now);
                mission.setStatus("COMPLETED");

                robot.setCurrentLocationNode(mission.getDestinationLocationNode());
                robot.setActiveMissionNumber(null);
                robot.setTotalMissionsCompleted(
                        (robot.getTotalMissionsCompleted() != null ? robot.getTotalMissionsCompleted() : 0L) + 1L);

                if ("BATTERY_CHARGE_RETURN".equalsIgnoreCase(mission.getMissionType())) {
                    robot.setOperationalStatus("CHARGING");
                } else {
                    robot.setOperationalStatus("IDLE");
                }
            }
            case "ABORTED_FAULT" -> {
                mission.setAbortOrFaultReason(
                        req.getFaultMessage() != null ? req.getFaultMessage() : "Robot obstacle/navigation fault");
                mission.setStatus("ABORTED_FAULT");

                robot.setOperationalStatus("FAULT");
                robot.setActiveMissionNumber(null);
                robot.setLastFaultCode(req.getFaultCode());
                robot.setLastFaultMessage(mission.getAbortOrFaultReason());
            }
            default -> throw new IllegalArgumentException("Unsupported mission callback eventStatus: " + eventStatus);
        }

        deviceRepository.save(robot);
        WcsRobotMission savedMission = missionRepository.save(mission);

        if ("COMPLETED".equals(savedMission.getStatus())) {
            outboxPublisher.recordEvent(
                    tenantId,
                    "WcsRobotMission",
                    savedMission.getId(),
                    "WCS_MISSION_COMPLETED",
                    OUTBOUND_PICKING_TOPIC,
                    Map.ofEntries(
                            Map.entry("tenantId", tenantId),
                            Map.entry("warehouseId", warehouseId),
                            Map.entry("missionNumber", savedMission.getMissionNumber()),
                            Map.entry("missionType", savedMission.getMissionType()),
                            Map.entry("assignedDeviceCode", robot.getDeviceCode()),
                            Map.entry("referenceDocumentNumber", safeStr(savedMission.getReferenceDocumentNumber(), "")),
                            Map.entry("podOrToteLpn", safeStr(savedMission.getPodOrToteLpn(), "")),
                            Map.entry("destinationLocationNode", savedMission.getDestinationLocationNode())
                    )
            );

            // Auto-dispatch robot to charging dock if battery dropped below threshold
            int threshold = robot.getLowBatteryThresholdPct() != null ? robot.getLowBatteryThresholdPct() : 20;
            if ("IDLE".equals(robot.getOperationalStatus())
                    && robot.getBatteryPct() != null && robot.getBatteryPct() <= threshold
                    && robot.getAssignedChargerNode() != null && !robot.getAssignedChargerNode().isBlank()) {

                DispatchWcsMissionRequest chargeReq = DispatchWcsMissionRequest.builder()
                        .missionType("BATTERY_CHARGE_RETURN")
                        .priority(1)
                        .preferredDeviceCode(robot.getDeviceCode())
                        .zoneCode(robot.getZoneCode())
                        .referenceDocumentType("SYSTEM_BATTERY")
                        .referenceDocumentNumber(robot.getDeviceCode())
                        .sourceLocationNode(robot.getCurrentLocationNode())
                        .destinationLocationNode(robot.getAssignedChargerNode())
                        .build();
                dispatchRobotMission(chargeReq);
            }
        }

        return savedMission;
    }

    // --- Pick-to-Light & Put-to-Light Wall Controller ---

    @Transactional
    public LightWallModuleCommand triggerLightWallModule(TriggerLightWallRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        String controllerCode = req.getWallControllerCode().trim().toUpperCase();
        WcsEquipmentDevice controller = getDeviceByCode(controllerCode);
        if ("OFFLINE".equalsIgnoreCase(controller.getOperationalStatus())
                || "FAULT".equalsIgnoreCase(controller.getOperationalStatus())) {
            throw new IllegalStateException("Light wall controller " + controllerCode + " is " + controller.getOperationalStatus());
        }

        LightWallModuleCommand cmd = new LightWallModuleCommand();
        cmd.setTenantId(tenantId);
        cmd.setWarehouseId(warehouseId);
        cmd.setCommandNumber("PTL-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        cmd.setLightMode(req.getLightMode() != null ? req.getLightMode().trim().toUpperCase() : "PUT_TO_LIGHT");
        cmd.setWallControllerCode(controllerCode);
        cmd.setBaySlotAddress(req.getBaySlotAddress().trim().toUpperCase());
        cmd.setReferenceDocumentNumber(req.getReferenceDocumentNumber());
        cmd.setOrderNumber(req.getOrderNumber());
        cmd.setSkuCode(req.getSkuCode());
        cmd.setItemBarcode(req.getItemBarcode());
        cmd.setLedColor(req.getLedColor() != null ? req.getLedColor().trim().toUpperCase() : "GREEN");
        cmd.setBlinkPattern(req.getBlinkPattern() != null ? req.getBlinkPattern().trim().toUpperCase() : "SOLID");
        cmd.setDisplayQuantity(req.getDisplayQuantity());
        cmd.setConfirmedQuantity(0);
        cmd.setTriggeredByOperatorId(req.getOperatorId());
        cmd.setIlluminatedAt(Instant.now());
        cmd.setStatus("ILLUMINATED");

        return lightWallRepository.save(cmd);
    }

    /**
     * Records physical operator button press on the Pick-to-Light / Put-to-Light bay module.
     */
    @Transactional
    public LightWallModuleCommand confirmLightButtonPress(
            String commandNumber, String operatorId, Integer pressedQuantity) {

        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        LightWallModuleCommand cmd = getLightCommandByNumber(commandNumber);
        if (!"ILLUMINATED".equals(cmd.getStatus())) {
            throw new IllegalStateException("Light module command is not ILLUMINATED: " + cmd.getStatus());
        }

        int actualQty = (pressedQuantity != null && pressedQuantity >= 0) ? pressedQuantity : cmd.getDisplayQuantity();
        boolean shortPressed = actualQty < cmd.getDisplayQuantity();

        cmd.setConfirmedQuantity(actualQty);
        cmd.setConfirmedByOperatorId(operatorId != null && !operatorId.isBlank() ? operatorId.trim() : "OP_PTL_01");
        cmd.setConfirmedAt(Instant.now());
        cmd.setStatus(shortPressed ? "SHORT_QUANTITY_PRESSED" : "BUTTON_CONFIRMED");

        LightWallModuleCommand saved = lightWallRepository.save(cmd);

        outboxPublisher.recordEvent(
                tenantId,
                "LightWallModuleCommand",
                saved.getId(),
                "PTL_LIGHT_CONFIRMED",
                OUTBOUND_PICKING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("commandNumber", saved.getCommandNumber()),
                        Map.entry("lightMode", saved.getLightMode()),
                        Map.entry("wallControllerCode", saved.getWallControllerCode()),
                        Map.entry("baySlotAddress", saved.getBaySlotAddress()),
                        Map.entry("orderNumber", safeStr(saved.getOrderNumber(), "")),
                        Map.entry("skuCode", safeStr(saved.getSkuCode(), "")),
                        Map.entry("displayQuantity", saved.getDisplayQuantity()),
                        Map.entry("confirmedQuantity", actualQty),
                        Map.entry("status", saved.getStatus()),
                        Map.entry("confirmedBy", saved.getConfirmedByOperatorId())
                )
        );
        return saved;
    }

    // --- Inline Conveyor Scanner & Pneumatic Diverter Routing ---

    @Transactional
    public ConveyorDiverterLog evaluateConveyorDivert(ConveyorDivertRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        String deviceCode = req.getDiverterDeviceCode().trim().toUpperCase();
        String barcode = req.getScannedBarcode().trim().toUpperCase();

        String routingAction;
        String targetChute;
        String rationale;

        double maxWeight = req.getMaxAllowedWeightKg() != null ? req.getMaxAllowedWeightKg() : 35.0;
        if (req.getMeasuredWeightKg() != null && req.getMeasuredWeightKg() > maxWeight) {
            routingAction = "QC_EXCEPTION_LANE";
            targetChute = "CHUTE-QC-OVERWEIGHT-01";
            rationale = String.format("Overweight check-weigher trigger (%.2f kg > %.2f kg limit)",
                    req.getMeasuredWeightKg(), maxWeight);
        } else if (barcode.startsWith("LPN-RMA") || barcode.startsWith("LPN-QC")) {
            routingAction = "QC_EXCEPTION_LANE";
            targetChute = "CHUTE-QC-INSPECT-02";
            rationale = "Returns/QC handling unit routed to inspection spur";
        } else if (barcode.startsWith("TOTE-BATCH") || barcode.startsWith("LPN-WAVE")) {
            routingAction = "PUT_WALL_SORT_LANE";
            targetChute = "CHUTE-SORT-WALL-01";
            rationale = "Multi-order batch pick tote diverted to Put-to-Light sortation wall";
        } else if (barcode.startsWith("CTN-") || barcode.startsWith("00")) {
            routingAction = "SHIPPING_OUTBOUND_LANE";
            targetChute = "CHUTE-STAGE-OUT-01";
            rationale = "Sealed outbound carton / SSCC-18 routed directly to shipping staging sorter";
        } else {
            routingAction = "PACK_BENCH_LANE";
            targetChute = "CHUTE-PACK-BENCH-01";
            rationale = "Standard single-order pick tote diverted to packing workstation";
        }

        ConveyorDiverterLog logEntry = new ConveyorDiverterLog();
        logEntry.setTenantId(tenantId);
        logEntry.setWarehouseId(warehouseId);
        logEntry.setDivertEventNumber("CNV-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        logEntry.setDiverterDeviceCode(deviceCode);
        logEntry.setScannerStationNode(req.getScannerStationNode());
        logEntry.setScannedBarcode(barcode);
        logEntry.setMeasuredWeightKg(req.getMeasuredWeightKg());
        logEntry.setRoutingAction(routingAction);
        logEntry.setTargetChuteOrLaneCode(targetChute);
        logEntry.setRoutingRationale(rationale);
        logEntry.setScannedAt(Instant.now());

        ConveyorDiverterLog saved = conveyorRepository.save(logEntry);

        outboxPublisher.recordEvent(
                tenantId,
                "ConveyorDiverterLog",
                saved.getId(),
                "CONVEYOR_DIVERT_ROUTED",
                OUTBOUND_PICKING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("divertEventNumber", saved.getDivertEventNumber()),
                        Map.entry("diverterDeviceCode", deviceCode),
                        Map.entry("scannedBarcode", barcode),
                        Map.entry("routingAction", routingAction),
                        Map.entry("targetChuteOrLaneCode", targetChute)
                )
        );
        return saved;
    }

    // --- Queries ---

    public WcsEquipmentDevice getDeviceByCode(String deviceCode) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return deviceRepository.findByTenantIdAndWarehouseIdAndDeviceCode(
                        tenantId, warehouseId, deviceCode.trim().toUpperCase())
                .orElseThrow(() -> new IllegalArgumentException("WCS equipment device not found: " + deviceCode));
    }

    public List<WcsEquipmentDevice> listDevices() {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return deviceRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    public WcsRobotMission getMissionByNumber(String missionNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return missionRepository.findByTenantIdAndWarehouseIdAndMissionNumber(
                        tenantId, warehouseId, missionNumber.trim().toUpperCase())
                .orElseThrow(() -> new IllegalArgumentException("WCS robot mission not found: " + missionNumber));
    }

    public List<WcsRobotMission> listMissions(String status) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (status != null && !status.isBlank()) {
            return missionRepository.findByTenantIdAndWarehouseIdAndStatus(
                    tenantId, warehouseId, status.trim().toUpperCase());
        }
        return missionRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    public LightWallModuleCommand getLightCommandByNumber(String commandNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return lightWallRepository.findByTenantIdAndWarehouseIdAndCommandNumber(
                        tenantId, warehouseId, commandNumber.trim().toUpperCase())
                .orElseThrow(() -> new IllegalArgumentException("Light wall command not found: " + commandNumber));
    }

    public List<LightWallModuleCommand> listLightCommands(String wallControllerCode, String status) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (wallControllerCode != null && !wallControllerCode.isBlank() && status != null && !status.isBlank()) {
            return lightWallRepository.findByTenantIdAndWarehouseIdAndWallControllerCodeAndStatus(
                    tenantId, warehouseId, wallControllerCode.trim().toUpperCase(), status.trim().toUpperCase());
        }
        return lightWallRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    public List<ConveyorDiverterLog> listConveyorLogs() {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return conveyorRepository.findByTenantIdAndWarehouseIdOrderByScannedAtDesc(tenantId, warehouseId);
    }

    // --- Internal Robot Selection Helper ---

    private Optional<WcsEquipmentDevice> selectAvailableRobot(
            String tenantId, String warehouseId, String preferredDeviceCode, String zoneCode, String missionType) {

        if (preferredDeviceCode != null && !preferredDeviceCode.isBlank()) {
            Optional<WcsEquipmentDevice> prefOpt = deviceRepository.findByTenantIdAndWarehouseIdAndDeviceCode(
                    tenantId, warehouseId, preferredDeviceCode.trim().toUpperCase());
            if (prefOpt.isPresent() && prefOpt.get().isActive()
                    && "IDLE".equalsIgnoreCase(prefOpt.get().getOperationalStatus())) {
                return prefOpt;
            }
        }

        List<WcsEquipmentDevice> idleRobots = deviceRepository
                .findByTenantIdAndWarehouseIdAndDeviceCategoryAndOperationalStatusAndActiveTrue(
                        tenantId, warehouseId, "AMR_ROBOT", "IDLE");

        boolean isChargeMission = "BATTERY_CHARGE_RETURN".equalsIgnoreCase(missionType);

        return idleRobots.stream()
                .filter(r -> isChargeMission
                        || (r.getBatteryPct() != null
                        && r.getBatteryPct() > (r.getLowBatteryThresholdPct() != null ? r.getLowBatteryThresholdPct() : 20)))
                .filter(r -> zoneCode == null || zoneCode.isBlank()
                        || r.getZoneCode() == null || zoneCode.equalsIgnoreCase(r.getZoneCode()))
                .max(Comparator.comparingInt(r -> r.getBatteryPct() != null ? r.getBatteryPct() : 100));
    }

    private String safeStr(String val, String fallback) {
        return (val != null && !val.isBlank() && !"null".equalsIgnoreCase(val)) ? val.trim() : fallback;
    }

    private String requireWarehouseId() {
        String wh = TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) {
            throw new IllegalArgumentException("X-Warehouse-Id header is required");
        }
        return wh;
    }
}