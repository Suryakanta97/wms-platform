package com.wms.inbound.appointment.controller;

import com.wms.common.api.ApiResponse;
import com.wms.inbound.appointment.dto.AppointmentRescheduleRequest;
import com.wms.inbound.appointment.dto.DockActionRequest;
import com.wms.inbound.appointment.model.InboundAppointment;
import com.wms.inbound.appointment.service.InboundAppointmentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/inbound/appointments")
@RequiredArgsConstructor
public class InboundAppointmentController {

    private final InboundAppointmentService appointmentService;

    @PostMapping
    public ResponseEntity<ApiResponse<InboundAppointment>> schedule(
            @Valid @RequestBody InboundAppointment request) {
        return ResponseEntity.ok(ApiResponse.ok(
                appointmentService.scheduleAppointment(request), "Inbound dock appointment scheduled"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<InboundAppointment>>> list(
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(
                appointmentService.listAppointments(status), "Appointments retrieved"));
    }

    @GetMapping("/{appointmentNumber}")
    public ResponseEntity<ApiResponse<InboundAppointment>> getByNumber(@PathVariable String appointmentNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                appointmentService.getByAppointmentNumber(appointmentNumber), "Appointment retrieved"));
    }

    @PostMapping("/{appointmentNumber}/reschedule")
    public ResponseEntity<ApiResponse<InboundAppointment>> reschedule(
            @PathVariable String appointmentNumber,
            @Valid @RequestBody AppointmentRescheduleRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                appointmentService.rescheduleAppointment(appointmentNumber, request), "Appointment rescheduled"));
    }

    @PostMapping("/{appointmentNumber}/check-in")
    public ResponseEntity<ApiResponse<InboundAppointment>> checkIn(
            @PathVariable String appointmentNumber,
            @RequestBody(required = false) DockActionRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                appointmentService.checkInAppointment(appointmentNumber, request), "Vehicle checked in"));
    }

    @PostMapping("/{appointmentNumber}/dock")
    public ResponseEntity<ApiResponse<InboundAppointment>> dock(
            @PathVariable String appointmentNumber,
            @RequestBody(required = false) DockActionRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                appointmentService.assignToDock(appointmentNumber, request), "Vehicle assigned to dock bay"));
    }

    @PostMapping("/{appointmentNumber}/complete")
    public ResponseEntity<ApiResponse<InboundAppointment>> complete(@PathVariable String appointmentNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                appointmentService.completeUnloading(appointmentNumber), "Dock unloading completed"));
    }

    @PostMapping("/{appointmentNumber}/cancel")
    public ResponseEntity<ApiResponse<InboundAppointment>> cancel(
            @PathVariable String appointmentNumber,
            @RequestBody(required = false) DockActionRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                appointmentService.cancelAppointment(appointmentNumber, request), "Appointment cancelled"));
    }
}