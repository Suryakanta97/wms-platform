package com.wms.picking.wcs.controller;

import com.wms.common.api.ApiResponse;
import com.wms.picking.wcs.dto.ConveyorDivertRequest;
import com.wms.picking.wcs.dto.DispatchWcsMissionRequest;
import com.wms.picking.wcs.dto.RegisterWcsDeviceRequest;
import com.wms.picking.wcs.dto.TriggerLightWallRequest;
import com.wms.picking.wcs.dto.WcsMissionCallbackRequest;
import com.wms.picking.wcs.model.ConveyorDiverterLog;
import com.wms.picking.wcs.model.LightWallModuleCommand;
import com.wms.picking.wcs.model.WcsEquipmentDevice;
import com.wms.picking.wcs.model.WcsRobotMission;
import com.wms.picking.wcs.service.WcsIntegrationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/picking/wcs")
@RequiredArgsConstructor
public class WcsIntegrationController {

    private final WcsIntegrationService wcsService;

    // --- Automation Equipment & Fleet Endpoints ---
    @PostMapping("/devices")
    public ResponseEntity<ApiResponse<WcsEquipmentDevice>> registerDevice(
            @Valid @RequestBody RegisterWcsDeviceRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                wcsService.registerDevice(request), "WCS automation device registered"));
    }

    @GetMapping("/devices")
    public ResponseEntity<ApiResponse<List<WcsEquipmentDevice>>> listDevices() {
        return ResponseEntity.ok(ApiResponse.ok(
                wcsService.listDevices(), "WCS automation devices retrieved"));
    }

    @GetMapping("/devices/{deviceCode}")
    public ResponseEntity<ApiResponse<WcsEquipmentDevice>> getDevice(@PathVariable String deviceCode) {
        return ResponseEntity.ok(ApiResponse.ok(
                wcsService.getDeviceByCode(deviceCode), "WCS automation device retrieved"));
    }

    @PostMapping("/devices/{deviceCode}/telemetry")
    public ResponseEntity<ApiResponse<WcsEquipmentDevice>> telemetry(
            @PathVariable String deviceCode,
            @RequestBody Map<String, Object> body) {
        String status = body.get("operationalStatus") != null ? String.valueOf(body.get("operationalStatus")) : null;
        Integer battery = body.get("batteryPct") != null ? Integer.parseInt(String.valueOf(body.get("batteryPct"))) : null;
        String node = body.get("currentLocationNode") != null ? String.valueOf(body.get("currentLocationNode")) : null;
        Double x = body.get("coordinateX") != null ? Double.parseDouble(String.valueOf(body.get("coordinateX"))) : null;
        Double y = body.get("coordinateY") != null ? Double.parseDouble(String.valueOf(body.get("coordinateY"))) : null;

        return ResponseEntity.ok(ApiResponse.ok(
                wcsService.updateDeviceTelemetry(deviceCode, status, battery, node, x, y),
                "WCS device telemetry updated"));
    }

    // --- AMR / AGV Robot Missions ---
    @PostMapping("/missions")
    public ResponseEntity<ApiResponse<WcsRobotMission>> dispatchMission(
            @Valid @RequestBody DispatchWcsMissionRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                wcsService.dispatchRobotMission(request), "WCS robot mission dispatched"));
    }

    @GetMapping("/missions")
    public ResponseEntity<ApiResponse<List<WcsRobotMission>>> listMissions(
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(
                wcsService.listMissions(status), "WCS robot missions retrieved"));
    }

    @GetMapping("/missions/{missionNumber}")
    public ResponseEntity<ApiResponse<WcsRobotMission>> getMission(@PathVariable String missionNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                wcsService.getMissionByNumber(missionNumber), "WCS robot mission retrieved"));
    }

    @PostMapping("/missions/{missionNumber}/callback")
    public ResponseEntity<ApiResponse<WcsRobotMission>> missionCallback(
            @PathVariable String missionNumber,
            @Valid @RequestBody WcsMissionCallbackRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                wcsService.processMissionCallback(missionNumber, request),
                "WCS robot mission telemetry callback processed"));
    }

    // --- Pick-to-Light & Put-to-Light Wall Controller ---
    @PostMapping("/light-wall/trigger")
    public ResponseEntity<ApiResponse<LightWallModuleCommand>> triggerLight(
            @Valid @RequestBody TriggerLightWallRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                wcsService.triggerLightWallModule(request), "Pick/Put-to-Light bay LED illuminated"));
    }

    @GetMapping("/light-wall/commands")
    public ResponseEntity<ApiResponse<List<LightWallModuleCommand>>> listLightCommands(
            @RequestParam(required = false) String wallControllerCode,
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(
                wcsService.listLightCommands(wallControllerCode, status),
                "Pick/Put-to-Light commands retrieved"));
    }

    @PostMapping("/light-wall/commands/{commandNumber}/confirm")
    public ResponseEntity<ApiResponse<LightWallModuleCommand>> confirmLight(
            @PathVariable String commandNumber,
            @RequestBody(required = false) Map<String, Object> body) {
        String opId = body != null && body.get("operatorId") != null ? String.valueOf(body.get("operatorId")) : "OP_PTL_01";
        Integer qty = body != null && body.get("confirmedQuantity") != null
                ? Integer.parseInt(String.valueOf(body.get("confirmedQuantity")))
                : null;
        return ResponseEntity.ok(ApiResponse.ok(
                wcsService.confirmLightButtonPress(commandNumber, opId, qty),
                "Pick/Put-to-Light physical button press confirmed"));
    }

    // --- Inline Conveyor Diverter Routing ---
    @PostMapping("/conveyor/divert")
    public ResponseEntity<ApiResponse<ConveyorDiverterLog>> evaluateDivert(
            @Valid @RequestBody ConveyorDivertRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                wcsService.evaluateConveyorDivert(request),
                "Conveyor diverter chute routing evaluated"));
    }

    @GetMapping("/conveyor/logs")
    public ResponseEntity<ApiResponse<List<ConveyorDiverterLog>>> listConveyorLogs() {
        return ResponseEntity.ok(ApiResponse.ok(
                wcsService.listConveyorLogs(), "Conveyor diverter logs retrieved"));
    }
}