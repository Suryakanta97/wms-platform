package com.wms.inbound.appointment.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.inbound.appointment.dto.AppointmentRescheduleRequest;
import com.wms.inbound.appointment.dto.DockActionRequest;
import com.wms.inbound.appointment.model.InboundAppointment;
import com.wms.inbound.appointment.repository.InboundAppointmentRepository;
import com.wms.inbound.asn.model.AdvanceShippingNotice;
import com.wms.inbound.asn.repository.AdvanceShippingNoticeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class InboundAppointmentService {

    private static final String INBOUND_TOPIC = "wms.inbound.events";

    private final InboundAppointmentRepository appointmentRepository;
    private final AdvanceShippingNoticeRepository asnRepository;
    private final OutboxPublisher outboxPublisher;

    @Transactional
    public InboundAppointment scheduleAppointment(InboundAppointment appointment) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId(appointment.getWarehouseId());

        validateSlotWindow(appointment.getSlotStart(), appointment.getSlotEnd());

        appointmentRepository.findByTenantIdAndWarehouseIdAndAppointmentNumber(
                        tenantId, warehouseId, appointment.getAppointmentNumber())
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("Appointment already exists: " + appointment.getAppointmentNumber());
                });

        ensureDockAvailable(warehouseId, appointment.getDockDoorCode(),
                appointment.getSlotStart(), appointment.getSlotEnd(), null);

        appointment.setTenantId(tenantId);
        appointment.setWarehouseId(warehouseId);
        appointment.setStatus("SCHEDULED");
        if (appointment.getAppointmentType() == null || appointment.getAppointmentType().isBlank()) {
            appointment.setAppointmentType("LIVE_UNLOAD");
        }

        // Validate and link any referenced ASNs to this appointment
        if (appointment.getAsnNumbers() != null && !appointment.getAsnNumbers().isEmpty()) {
            for (String asnNumber : appointment.getAsnNumbers()) {
                AdvanceShippingNotice asn = asnRepository
                        .findByTenantIdAndWarehouseIdAndAsnNumber(tenantId, warehouseId, asnNumber)
                        .orElseThrow(() -> new IllegalArgumentException("Linked ASN not found: " + asnNumber));
                if ("CANCELLED".equals(asn.getStatus()) || "RECEIVED".equals(asn.getStatus())) {
                    throw new IllegalStateException("Cannot link ASN " + asnNumber + " in status: " + asn.getStatus());
                }
                asn.setAppointmentId(appointment.getAppointmentNumber());
                if (appointment.getVehicleNumber() != null && asn.getVehicleNumber() == null) {
                    asn.setVehicleNumber(appointment.getVehicleNumber());
                }
                asnRepository.save(asn);
            }
        }

        InboundAppointment saved = appointmentRepository.save(appointment);

        outboxPublisher.recordEvent(
                tenantId,
                "InboundAppointment",
                saved.getId(),
                "APPOINTMENT_SCHEDULED",
                INBOUND_TOPIC,
                Map.of(
                        "tenantId", tenantId,
                        "warehouseId", warehouseId,
                        "appointmentNumber", saved.getAppointmentNumber(),
                        "dockDoorCode", saved.getDockDoorCode(),
                        "slotStart", saved.getSlotStart().toString(),
                        "slotEnd", saved.getSlotEnd().toString()
                )
        );
        return saved;
    }

    @Transactional
    public InboundAppointment rescheduleAppointment(String appointmentNumber, AppointmentRescheduleRequest request) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId(null);

        validateSlotWindow(request.getNewSlotStart(), request.getNewSlotEnd());

        InboundAppointment appt = getByAppointmentNumber(appointmentNumber);
        if (!"SCHEDULED".equals(appt.getStatus())) {
            throw new IllegalStateException("Only SCHEDULED appointments can be rescheduled. Current: " + appt.getStatus());
        }

        String targetDock = (request.getNewDockDoorCode() != null && !request.getNewDockDoorCode().isBlank())
                ? request.getNewDockDoorCode()
                : appt.getDockDoorCode();

        ensureDockAvailable(warehouseId, targetDock, request.getNewSlotStart(), request.getNewSlotEnd(), appt.getId());

        appt.setDockDoorCode(targetDock);
        appt.setSlotStart(request.getNewSlotStart());
        appt.setSlotEnd(request.getNewSlotEnd());
        appt.setCancelOrRescheduleReason(request.getReason());

        InboundAppointment saved = appointmentRepository.save(appt);

        outboxPublisher.recordEvent(
                tenantId,
                "InboundAppointment",
                saved.getId(),
                "APPOINTMENT_RESCHEDULED",
                INBOUND_TOPIC,
                Map.of(
                        "tenantId", tenantId,
                        "warehouseId", warehouseId,
                        "appointmentNumber", saved.getAppointmentNumber(),
                        "dockDoorCode", saved.getDockDoorCode(),
                        "slotStart", saved.getSlotStart().toString(),
                        "slotEnd", saved.getSlotEnd().toString()
                )
        );
        return saved;
    }

    /**
     * Marks vehicle checked in at security gate (also invoked automatically by Module 05 Gate Management).
     */
    @Transactional
    public InboundAppointment checkInAppointment(String appointmentNumber, DockActionRequest request) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId(null);

        InboundAppointment appt = getByAppointmentNumber(appointmentNumber);
        if (!"SCHEDULED".equals(appt.getStatus())) {
            throw new IllegalStateException("Cannot check in appointment from status: " + appt.getStatus());
        }

        appt.setStatus("CHECKED_IN");
        appt.setActualCheckInAt(Instant.now());
        if (request != null) {
            if (request.getGateEntryId() != null) appt.setGateEntryId(request.getGateEntryId());
            if (request.getVehicleNumber() != null) appt.setVehicleNumber(request.getVehicleNumber());
            if (request.getDriverName() != null) appt.setDriverName(request.getDriverName());
            if (request.getDriverPhone() != null) appt.setDriverPhone(request.getDriverPhone());
        }

        InboundAppointment saved = appointmentRepository.save(appt);

        outboxPublisher.recordEvent(
                tenantId,
                "InboundAppointment",
                saved.getId(),
                "APPOINTMENT_CHECKED_IN",
                INBOUND_TOPIC,
                Map.of(
                        "tenantId", tenantId,
                        "warehouseId", warehouseId,
                        "appointmentNumber", saved.getAppointmentNumber(),
                        "gateEntryId", String.valueOf(saved.getGateEntryId())
                )
        );
        return saved;
    }

    /**
     * Assigns truck to dock bay for unloading.
     */
    @Transactional
    public InboundAppointment assignToDock(String appointmentNumber, DockActionRequest request) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId(null);

        InboundAppointment appt = getByAppointmentNumber(appointmentNumber);
        if (!"SCHEDULED".equals(appt.getStatus()) && !"CHECKED_IN".equals(appt.getStatus())) {
            throw new IllegalStateException("Cannot dock vehicle from status: " + appt.getStatus());
        }

        if (request != null && request.getDockDoorCode() != null && !request.getDockDoorCode().isBlank()) {
            ensureDockAvailable(warehouseId, request.getDockDoorCode(), appt.getSlotStart(), appt.getSlotEnd(), appt.getId());
            appt.setDockDoorCode(request.getDockDoorCode());
        }

        appt.setStatus("DOCKED");
        appt.setDockedAt(Instant.now());
        InboundAppointment saved = appointmentRepository.save(appt);

        outboxPublisher.recordEvent(
                tenantId,
                "InboundAppointment",
                saved.getId(),
                "APPOINTMENT_DOCKED",
                INBOUND_TOPIC,
                Map.of(
                        "tenantId", tenantId,
                        "warehouseId", warehouseId,
                        "appointmentNumber", saved.getAppointmentNumber(),
                        "dockDoorCode", saved.getDockDoorCode()
                )
        );
        return saved;
    }

    @Transactional
    public InboundAppointment completeUnloading(String appointmentNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId(null);

        InboundAppointment appt = getByAppointmentNumber(appointmentNumber);
        if (!"DOCKED".equals(appt.getStatus())) {
            throw new IllegalStateException("Only DOCKED appointments can complete unloading. Current: " + appt.getStatus());
        }

        appt.setStatus("UNLOADING_COMPLETED");
        appt.setUnloadingCompletedAt(Instant.now());
        InboundAppointment saved = appointmentRepository.save(appt);

        outboxPublisher.recordEvent(
                tenantId,
                "InboundAppointment",
                saved.getId(),
                "APPOINTMENT_UNLOADING_COMPLETED",
                INBOUND_TOPIC,
                Map.of(
                        "tenantId", tenantId,
                        "warehouseId", warehouseId,
                        "appointmentNumber", saved.getAppointmentNumber(),
                        "dockDoorCode", saved.getDockDoorCode()
                )
        );
        return saved;
    }

    @Transactional
    public InboundAppointment cancelAppointment(String appointmentNumber, DockActionRequest request) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId(null);

        InboundAppointment appt = getByAppointmentNumber(appointmentNumber);
        if ("DOCKED".equals(appt.getStatus()) || "UNLOADING_COMPLETED".equals(appt.getStatus())) {
            throw new IllegalStateException("Cannot cancel appointment in status: " + appt.getStatus());
        }

        appt.setStatus("CANCELLED");
        appt.setCancelOrRescheduleReason(request != null ? request.getReason() : "Cancelled");
        InboundAppointment saved = appointmentRepository.save(appt);

        outboxPublisher.recordEvent(
                tenantId,
                "InboundAppointment",
                saved.getId(),
                "APPOINTMENT_CANCELLED",
                INBOUND_TOPIC,
                Map.of(
                        "tenantId", tenantId,
                        "warehouseId", warehouseId,
                        "appointmentNumber", saved.getAppointmentNumber(),
                        "reason", saved.getCancelOrRescheduleReason()
                )
        );
        return saved;
    }

    public InboundAppointment getByAppointmentNumber(String appointmentNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId(null);
        return appointmentRepository
                .findByTenantIdAndWarehouseIdAndAppointmentNumber(tenantId, warehouseId, appointmentNumber)
                .orElseThrow(() -> new IllegalArgumentException("Appointment not found: " + appointmentNumber));
    }

    public List<InboundAppointment> listAppointments(String status) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId(null);
        if (status != null && !status.isBlank()) {
            return appointmentRepository.findByTenantIdAndWarehouseIdAndStatus(tenantId, warehouseId, status.toUpperCase());
        }
        return appointmentRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    private void validateSlotWindow(Instant start, Instant end) {
        if (start == null || end == null || !end.isAfter(start)) {
            throw new IllegalArgumentException("slotEnd must be strictly after slotStart");
        }
    }

    private void ensureDockAvailable(String warehouseId, String dockDoorCode, Instant start, Instant end, String excludeId) {
        List<InboundAppointment> conflicts = appointmentRepository
                .findConflictingAppointments(warehouseId, dockDoorCode, start, end)
                .stream()
                .filter(a -> excludeId == null || !excludeId.equals(a.getId()))
                .toList();

        if (!conflicts.isEmpty()) {
            throw new IllegalStateException(String.format(
                    "Dock door %s in warehouse %s is already booked between %s and %s (conflict: %s)",
                    dockDoorCode, warehouseId, start, end, conflicts.getFirst().getAppointmentNumber()
            ));
        }
    }

    private String requireWarehouseId(String payloadWh) {
        String wh = (payloadWh != null && !payloadWh.isBlank()) ? payloadWh : TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) {
            throw new IllegalArgumentException("X-Warehouse-Id header or warehouseId field is required");
        }
        return wh;
    }
}