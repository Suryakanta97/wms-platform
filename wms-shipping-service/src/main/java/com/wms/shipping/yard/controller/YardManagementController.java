package com.wms.shipping.yard.controller;

import com.wms.common.api.ApiResponse;
import com.wms.shipping.yard.dto.AssignYardOrDockRequest;
import com.wms.shipping.yard.dto.GateCheckInRequest;
import com.wms.shipping.yard.dto.GateCheckOutRequest;
import com.wms.shipping.yard.dto.RegisterYardLocationRequest;
import com.wms.shipping.yard.dto.ScheduleDockAppointmentRequest;
import com.wms.shipping.yard.dto.YardOverviewBoardDto;
import com.wms.shipping.yard.model.DockAppointment;
import com.wms.shipping.yard.model.YardJockeyMoveTask;
import com.wms.shipping.yard.model.YardLocation;
import com.wms.shipping.yard.service.YardManagementService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/shipping/yard")
@RequiredArgsConstructor
public class YardManagementController {

    private final YardManagementService yardService;

    // --- Yard Parking Slots & Dock Doors ---
    @PostMapping("/locations")
    public ResponseEntity<ApiResponse<YardLocation>> registerLocation(
            @Valid @RequestBody RegisterYardLocationRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                yardService.registerYardLocation(request), "Yard/Dock location registered"));
    }

    @GetMapping("/locations")
    public ResponseEntity<ApiResponse<List<YardLocation>>> listLocations() {
        return ResponseEntity.ok(ApiResponse.ok(
                yardService.listYardLocations(), "Yard/Dock locations retrieved"));
    }

    @PostMapping("/locations/{yardLocationCode}/status")
    public ResponseEntity<ApiResponse<YardLocation>> updateLocationStatus(
            @PathVariable String yardLocationCode,
            @RequestBody Map<String, String> body) {
        String status = body.getOrDefault("operationalStatus", "AVAILABLE");
        String reason = body.get("reason");
        return ResponseEntity.ok(ApiResponse.ok(
                yardService.updateYardLocationMaintenance(yardLocationCode, status, reason),
                "Yard/Dock location status updated"));
    }

    // --- Dock Door Appointments, Gate-In, Spotting & Gate-Out ---
    @PostMapping("/appointments")
    public ResponseEntity<ApiResponse<DockAppointment>> scheduleAppointment(
            @Valid @RequestBody ScheduleDockAppointmentRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                yardService.scheduleAppointment(request), "Dock door appointment scheduled"));
    }

    @GetMapping("/appointments")
    public ResponseEntity<ApiResponse<List<DockAppointment>>> listAppointments(
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(
                yardService.listAppointments(status), "Dock appointments retrieved"));
    }

    @GetMapping("/appointments/{appointmentNumber}")
    public ResponseEntity<ApiResponse<DockAppointment>> getAppointment(@PathVariable String appointmentNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                yardService.getByAppointmentNumber(appointmentNumber), "Dock appointment retrieved"));
    }

    @PostMapping("/appointments/{appointmentNumber}/gate-in")
    public ResponseEntity<ApiResponse<DockAppointment>> gateCheckIn(
            @PathVariable String appointmentNumber,
            @Valid @RequestBody GateCheckInRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                yardService.gateCheckIn(appointmentNumber, request), "Vehicle checked in at security gate"));
    }

    @PostMapping("/appointments/{appointmentNumber}/move")
    public ResponseEntity<ApiResponse<DockAppointment>> moveInYard(
            @PathVariable String appointmentNumber,
            @Valid @RequestBody AssignYardOrDockRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                yardService.moveTrailerInYard(appointmentNumber, request),
                "Yard jockey trailer move completed"));
    }

    @PostMapping("/appointments/{appointmentNumber}/work-complete")
    public ResponseEntity<ApiResponse<DockAppointment>> completeWork(@PathVariable String appointmentNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                yardService.markDockWorkCompleted(appointmentNumber),
                "Dock loading/unloading work marked completed"));
    }

    @PostMapping("/appointments/{appointmentNumber}/gate-out")
    public ResponseEntity<ApiResponse<DockAppointment>> gateCheckOut(
            @PathVariable String appointmentNumber,
            @Valid @RequestBody GateCheckOutRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                yardService.gateCheckOut(appointmentNumber, request),
                "Vehicle checked out and Gate-Out pass issued"));
    }

    @PostMapping("/appointments/{appointmentNumber}/cancel")
    public ResponseEntity<ApiResponse<DockAppointment>> cancelAppointment(
            @PathVariable String appointmentNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String reason = body != null ? body.get("reason") : "Cancelled";
        return ResponseEntity.ok(ApiResponse.ok(
                yardService.cancelAppointment(appointmentNumber, reason), "Dock appointment cancelled"));
    }

    // --- Yard Jockey Move History & Control Tower Board ---
    @GetMapping("/jockey-moves")
    public ResponseEntity<ApiResponse<List<YardJockeyMoveTask>>> listJockeyMoves(
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(
                yardService.listJockeyMoves(status), "Yard jockey move tasks retrieved"));
    }

    @GetMapping("/board")
    public ResponseEntity<ApiResponse<YardOverviewBoardDto>> yardOverviewBoard() {
        return ResponseEntity.ok(ApiResponse.ok(
                yardService.buildYardOverviewBoard(), "Real-time yard and dock overview board retrieved"));
    }
}