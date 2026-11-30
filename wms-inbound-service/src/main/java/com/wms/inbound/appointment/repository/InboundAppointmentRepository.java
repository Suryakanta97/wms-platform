package com.wms.inbound.appointment.repository;

import com.wms.inbound.appointment.model.InboundAppointment;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface InboundAppointmentRepository extends MongoRepository<InboundAppointment, String> {

    List<InboundAppointment> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<InboundAppointment> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    Optional<InboundAppointment> findByTenantIdAndWarehouseIdAndAppointmentNumber(
            String tenantId, String warehouseId, String appointmentNumber);

    /**
     * Finds any active appointment on the same physical dock door whose [slotStart, slotEnd) overlaps
     * with the requested window: existing.slotStart < requestedEnd AND existing.slotEnd > requestedStart.
     */
    @Query("{ 'warehouseId': ?0, 'dockDoorCode': ?1, 'status': { $in: ['SCHEDULED', 'CHECKED_IN', 'DOCKED'] }, 'slotStart': { $lt: ?3 }, 'slotEnd': { $gt: ?2 } }")
    List<InboundAppointment> findConflictingAppointments(
            String warehouseId, String dockDoorCode, Instant requestedStart, Instant requestedEnd);
}