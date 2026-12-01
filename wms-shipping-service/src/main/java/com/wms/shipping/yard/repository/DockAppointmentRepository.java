package com.wms.shipping.yard.repository;

import com.wms.shipping.yard.model.DockAppointment;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface DockAppointmentRepository extends MongoRepository<DockAppointment, String> {

    List<DockAppointment> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<DockAppointment> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    List<DockAppointment> findByWarehouseIdAndScheduledDockDoorCodeAndStatusIn(
            String warehouseId, String scheduledDockDoorCode, List<String> activeStatuses);

    Optional<DockAppointment> findByTenantIdAndWarehouseIdAndAppointmentNumber(
            String tenantId, String warehouseId, String appointmentNumber);

    Optional<DockAppointment> findFirstByTenantIdAndWarehouseIdAndLoadNumberAndStatusInOrderByCreatedAtDesc(
            String tenantId, String warehouseId, String loadNumber, List<String> activeStatuses);

    Optional<DockAppointment> findFirstByTenantIdAndWarehouseIdAndAsnNumberAndStatusInOrderByCreatedAtDesc(
            String tenantId, String warehouseId, String asnNumber, List<String> activeStatuses);
}