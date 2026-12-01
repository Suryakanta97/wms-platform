package com.wms.shipping.loading.controller;

import com.wms.common.api.ApiResponse;
import com.wms.shipping.loading.dto.CompleteLoadingSealRequest;
import com.wms.shipping.loading.dto.ScanLoadUnitRequest;
import com.wms.shipping.loading.dto.StartLoadingSessionRequest;
import com.wms.shipping.loading.model.LoadingVerificationSession;
import com.wms.shipping.loading.service.LoadingVerificationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/shipping/loading")
@RequiredArgsConstructor
public class LoadingVerificationController {

    private final LoadingVerificationService verificationService;

    @PostMapping("/sessions")
    public ResponseEntity<ApiResponse<LoadingVerificationSession>> startOrGetSession(
            @Valid @RequestBody StartLoadingSessionRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                verificationService.startOrGetSession(request), "Loading verification session ready"));
    }

    @GetMapping("/sessions")
    public ResponseEntity<ApiResponse<List<LoadingVerificationSession>>> list(
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(
                verificationService.listSessions(status), "Loading verification sessions retrieved"));
    }

    @GetMapping("/sessions/{verificationNumber}")
    public ResponseEntity<ApiResponse<LoadingVerificationSession>> getByNumber(
            @PathVariable String verificationNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                verificationService.getByVerificationNumber(verificationNumber),
                "Loading verification session retrieved"));
    }

    @PostMapping("/sessions/{verificationNumber}/scan-unit")
    public ResponseEntity<ApiResponse<LoadingVerificationSession>> scanUnit(
            @PathVariable String verificationNumber,
            @Valid @RequestBody ScanLoadUnitRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                verificationService.scanAndVerifyUnit(verificationNumber, request),
                "Handling unit verified and loaded onto truck"));
    }

    @PostMapping("/sessions/{verificationNumber}/unload-unit")
    public ResponseEntity<ApiResponse<LoadingVerificationSession>> unloadUnit(
            @PathVariable String verificationNumber,
            @RequestBody Map<String, String> body) {
        String lpn = body.get("handlingUnitLpn");
        String operatorId = body.getOrDefault("operatorId", "OP_DOCK_01");
        String reason = body.get("reason");
        return ResponseEntity.ok(ApiResponse.ok(
                verificationService.unloadUnit(verificationNumber, lpn, operatorId, reason),
                "Handling unit unloaded from truck"));
    }

    @PostMapping("/sessions/{verificationNumber}/complete-seal")
    public ResponseEntity<ApiResponse<LoadingVerificationSession>> completeAndSeal(
            @PathVariable String verificationNumber,
            @Valid @RequestBody CompleteLoadingSealRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                verificationService.completeAndSealTrailer(verificationNumber, request),
                "Trailer loading verified and door sealed"));
    }
}