package com.wms.inbound.gate.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.inbound.appointment.dto.DockActionRequest;
import com.wms.inbound.appointment.model.InboundAppointment;
import com.wms.inbound.appointment.service.InboundAppointmentService;
import com.wms.inbound.asn.dto.AsnLifecycleRequest;
import com.wms.inbound.asn.model.AdvanceShippingNotice;
import com.wms.inbound.asn.service.AdvanceShippingNoticeService;
import com.wms.inbound.gate.dto.GateCheckInRequest;
import com.wms.inbound.gate.dto.GateCheckOutRequest;
import com.wms.inbound.gate.dto.WeighbridgeUpdateRequest;
import com.wms.inbound.gate.model.GateEntry;
import com.wms.inbound.gate.model.SecurityInspection;
import com.wms.inbound.gate.repository.GateEntryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class GateManagementService {

    private static final String INBOUND_TOPIC = "wms.inbound.events";
    private static final List<String> ON_PREMISES_STATUSES =
            List.of("GATE_IN", "YARD_WAITING", "AT_DOCK", "READY_FOR_EXIT");

    private final GateEntryRepository gateEntryRepository;
    private final InboundAppointmentService appointmentService;
    private final AdvanceShippingNoticeService asnService;
    private final OutboxPublisher outboxPublisher;

    @Transactional
    public GateEntry recordGateIn(GateCheckInRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        gateEntryRepository.findByTenantIdAndWarehouseIdAndGateEntryNumber(
                        tenantId, warehouseId, req.getGateEntryNumber())
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("Gate entry already exists: " + req.getGateEntryNumber());
                });

        String normalizedVehicle = req.getVehicleNumber().trim().toUpperCase();
        gateEntryRepository.findFirstByWarehouseIdAndVehicleNumberAndStatusIn(
                        warehouseId, normalizedVehicle, ON_PREMISES_STATUSES)
                .ifPresent(active -> {
                    throw new IllegalStateException(
                            "Vehicle " + normalizedVehicle + " is already inside premises under " + active.getGateEntryNumber());
                });

        GateEntry entry = new GateEntry();
        entry.setTenantId(tenantId);
        entry.setWarehouseId(warehouseId);
        entry.setGateEntryNumber(req.getGateEntryNumber());
        entry.setGateCode(req.getGateCode());
        entry.setMovementDirection(req.getMovementDirection() != null ? req.getMovementDirection().toUpperCase() : "INBOUND");
        entry.setOwnerCustomerCode(req.getOwnerCustomerCode());
        entry.setVehicleNumber(normalizedVehicle);
        entry.setVehicleType(req.getVehicleType());
        entry.setCarrierCode(req.getCarrierCode());
        entry.setTransporterName(req.getTransporterName());
        entry.setDriverName(req.getDriverName());
        entry.setDriverLicenseNumber(req.getDriverLicenseNumber());
        entry.setDriverPhone(req.getDriverPhone());
        entry.setHelperName(req.getHelperName());
        entry.setAppointmentNumber(req.getAppointmentNumber());
        entry.setPoNumbers(req.getPoNumbers());
        entry.setSecurityInspection(req.getSecurityInspection());
        entry.setGrossWeightKg(req.getGrossWeightKg());
        entry.setEntrySecurityGuardId(req.getSecurityGuardId());
        entry.setGateInAt(Instant.now());
        entry.setCustomAttributes(req.getCustomAttributes());

        // Enforce broken-seal security rule if configured for this customer
        SecurityInspection inspection = req.getSecurityInspection();
        if (inspection != null && req.isRejectOnBrokenSeal() && !inspection.isSealIntact()) {
            entry.setStatus("REJECTED_AT_GATE");
            entry.setRejectionReason("Security seal broken or tampered at gate inspection");
            GateEntry rejected = gateEntryRepository.save(entry);

            outboxPublisher.recordEvent(
                    tenantId,
                    "GateEntry",
                    rejected.getId(),
                    "GATE_ENTRY_REJECTED",
                    INBOUND_TOPIC,
                    Map.of(
                            "tenantId", tenantId,
                            "warehouseId", warehouseId,
                            "gateEntryNumber", rejected.getGateEntryNumber(),
                            "vehicleNumber", rejected.getVehicleNumber(),
                            "reason", rejected.getRejectionReason()
                    )
            );
            return rejected;
        }

        // Collect all ASNs from request and from linked Appointment
        Set<String> resolvedAsns = new LinkedHashSet<>();
        if (req.getAsnNumbers() != null) {
            resolvedAsns.addAll(req.getAsnNumbers());
        }

        if (req.getAppointmentNumber() != null && !req.getAppointmentNumber().isBlank()) {
            DockActionRequest checkIn = new DockActionRequest();
            checkIn.setGateEntryId(req.getGateEntryNumber());
            checkIn.setVehicleNumber(normalizedVehicle);
            checkIn.setDriverName(req.getDriverName());
            checkIn.setDriverPhone(req.getDriverPhone());

            InboundAppointment checkedInAppt = appointmentService.checkInAppointment(req.getAppointmentNumber(), checkIn);
            if (checkedInAppt.getAsnNumbers() != null) {
                resolvedAsns.addAll(checkedInAppt.getAsnNumbers());
            }
        }

        entry.setAsnNumbers(List.copyOf(resolvedAsns));
        entry.setStatus("GATE_IN");

        // Automatically transition eligible ASNs to ARRIVED_AT_GATE
        for (String asnNumber : resolvedAsns) {
            AdvanceShippingNotice asn = asnService.getByAsnNumber(asnNumber);
            if ("CREATED".equals(asn.getStatus()) || "IN_TRANSIT".equals(asn.getStatus())) {
                AsnLifecycleRequest arriveReq = new AsnLifecycleRequest();
                arriveReq.setGateEntryId(req.getGateEntryNumber());
                arriveReq.setVehicleNumber(normalizedVehicle);
                asnService.markArrivedAtGate(asnNumber, arriveReq);
            }
        }

        GateEntry saved = gateEntryRepository.save(entry);

        outboxPublisher.recordEvent(
                tenantId,
                "GateEntry",
                saved.getId(),
                "VEHICLE_GATE_IN",
                INBOUND_TOPIC,
                Map.of(
                        "tenantId", tenantId,
                        "warehouseId", warehouseId,
                        "gateEntryNumber", saved.getGateEntryNumber(),
                        "vehicleNumber", saved.getVehicleNumber(),
                        "appointmentNumber", String.valueOf(saved.getAppointmentNumber()),
                        "asnNumbers", saved.getAsnNumbers()
                )
        );
        return saved;
    }

    @Transactional
    public GateEntry recordWeighbridge(String gateEntryNumber, WeighbridgeUpdateRequest req) {
        GateEntry entry = getByGateEntryNumber(gateEntryNumber);
        if ("GATE_OUT".equals(entry.getStatus()) || "REJECTED_AT_GATE".equals(entry.getStatus())) {
            throw new IllegalStateException("Cannot update weighbridge for closed gate entry: " + entry.getStatus());
        }

        if (req.getGrossWeightKg() != null) {
            entry.setGrossWeightKg(req.getGrossWeightKg());
        }
        if (req.getTareWeightKg() != null) {
            entry.setTareWeightKg(req.getTareWeightKg());
        }
        if (entry.getGrossWeightKg() != null && entry.getTareWeightKg() != null) {
            entry.setNetWeightKg(Math.max(0.0, entry.getGrossWeightKg() - entry.getTareWeightKg()));
        }

        return gateEntryRepository.save(entry);
    }

    @Transactional
    public GateEntry approveForExit(String gateEntryNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        GateEntry entry = getByGateEntryNumber(gateEntryNumber);
        if ("GATE_OUT".equals(entry.getStatus()) || "REJECTED_AT_GATE".equals(entry.getStatus())) {
            throw new IllegalStateException("Invalid gate entry status for exit approval: " + entry.getStatus());
        }

        entry.setStatus("READY_FOR_EXIT");
        entry.setGateOutPassNumber("GOP-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        GateEntry saved = gateEntryRepository.save(entry);

        outboxPublisher.recordEvent(
                tenantId,
                "GateEntry",
                saved.getId(),
                "GATE_EXIT_APPROVED",
                INBOUND_TOPIC,
                Map.of(
                        "tenantId", tenantId,
                        "warehouseId", warehouseId,
                        "gateEntryNumber", saved.getGateEntryNumber(),
                        "gateOutPassNumber", saved.getGateOutPassNumber()
                )
        );
        return saved;
    }

    @Transactional
    public GateEntry recordGateOut(String gateEntryNumber, GateCheckOutRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        GateEntry entry = getByGateEntryNumber(gateEntryNumber);
        if ("GATE_OUT".equals(entry.getStatus())) {
            throw new IllegalStateException("Vehicle has already exited under " + gateEntryNumber);
        }
        if (!"READY_FOR_EXIT".equals(entry.getStatus()) && !"REJECTED_AT_GATE".equals(entry.getStatus())) {
            throw new IllegalStateException(
                    "Vehicle must be approved for exit (READY_FOR_EXIT) before Gate-Out. Current: " + entry.getStatus());
        }
        if (!req.isEmptyVehicleVerified() && "INBOUND".equals(entry.getMovementDirection())) {
            throw new IllegalStateException("Security must verify empty vehicle before inbound truck Gate-Out");
        }

        if (req.getTareWeightKg() != null) {
            entry.setTareWeightKg(req.getTareWeightKg());
            if (entry.getGrossWeightKg() != null) {
                entry.setNetWeightKg(Math.max(0.0, entry.getGrossWeightKg() - entry.getTareWeightKg()));
            }
        }

        entry.setStatus("GATE_OUT");
        entry.setExitSecurityGuardId(req.getSecurityGuardId());
        entry.setGateOutAt(Instant.now());

        GateEntry saved = gateEntryRepository.save(entry);

        outboxPublisher.recordEvent(
                tenantId,
                "GateEntry",
                saved.getId(),
                "VEHICLE_GATE_OUT",
                INBOUND_TOPIC,
                Map.of(
                        "tenantId", tenantId,
                        "warehouseId", warehouseId,
                        "gateEntryNumber", saved.getGateEntryNumber(),
                        "vehicleNumber", saved.getVehicleNumber(),
                        "netWeightKg", saved.getNetWeightKg() != null ? saved.getNetWeightKg() : 0.0
                )
        );
        return saved;
    }

    public GateEntry getByGateEntryNumber(String gateEntryNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return gateEntryRepository
                .findByTenantIdAndWarehouseIdAndGateEntryNumber(tenantId, warehouseId, gateEntryNumber)
                .orElseThrow(() -> new IllegalArgumentException("Gate entry not found: " + gateEntryNumber));
    }

    public List<GateEntry> listGateEntries(String status) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (status != null && !status.isBlank()) {
            return gateEntryRepository.findByTenantIdAndWarehouseIdAndStatus(tenantId, warehouseId, status.toUpperCase());
        }
        return gateEntryRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    private String requireWarehouseId() {
        String wh = TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) {
            throw new IllegalArgumentException("X-Warehouse-Id header is required");
        }
        return wh;
    }
}