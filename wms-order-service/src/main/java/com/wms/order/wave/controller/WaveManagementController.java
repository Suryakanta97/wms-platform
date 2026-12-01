package com.wms.order.wave.controller;

import com.wms.common.api.ApiResponse;
import com.wms.order.wave.dto.AutoPlanWaveRequest;
import com.wms.order.wave.dto.CreateWaveRequest;
import com.wms.order.wave.dto.WaveReleaseRequest;
import com.wms.order.wave.model.PickWave;
import com.wms.order.wave.service.WaveManagementService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/orders/waves")
@RequiredArgsConstructor
public class WaveManagementController {

    private final WaveManagementService waveService;

    @PostMapping
    public ResponseEntity<ApiResponse<PickWave>> create(@Valid @RequestBody CreateWaveRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                waveService.createWave(request), "Pick wave created"));
    }

    @PostMapping("/auto-plan")
    public ResponseEntity<ApiResponse<PickWave>> autoPlan(@RequestBody(required = false) AutoPlanWaveRequest request) {
        AutoPlanWaveRequest effectiveReq = request != null ? request : new AutoPlanWaveRequest();
        return ResponseEntity.ok(ApiResponse.ok(
                waveService.autoPlanWave(effectiveReq), "Pick wave auto-planned from eligible orders"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<PickWave>>> list(@RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(
                waveService.listWaves(status), "Pick waves retrieved"));
    }

    @GetMapping("/{waveNumber}")
    public ResponseEntity<ApiResponse<PickWave>> getByNumber(@PathVariable String waveNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                waveService.getByWaveNumber(waveNumber), "Pick wave retrieved"));
    }

    @PostMapping("/{waveNumber}/release")
    public ResponseEntity<ApiResponse<PickWave>> release(
            @PathVariable String waveNumber,
            @RequestBody(required = false) WaveReleaseRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                waveService.releaseWave(waveNumber, request), "Wave released to picking"));
    }

    @PostMapping("/{waveNumber}/cancel")
    public ResponseEntity<ApiResponse<PickWave>> cancel(
            @PathVariable String waveNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String reason = body != null ? body.get("reason") : "Cancelled";
        return ResponseEntity.ok(ApiResponse.ok(
                waveService.cancelWave(waveNumber, reason), "Wave cancelled"));
    }
}