package com.wms.analytics.labor.repository;

import com.wms.analytics.labor.model.ShiftRosterAssignment;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface ShiftRosterRepository extends MongoRepository<ShiftRosterAssignment, String> {

    List<ShiftRosterAssignment> findByTenantIdAndWarehouseIdAndShiftDate(
            String tenantId, String warehouseId, LocalDate shiftDate);

    List<ShiftRosterAssignment> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    Optional<ShiftRosterAssignment> findByTenantIdAndWarehouseIdAndRosterNumber(
            String tenantId, String warehouseId, String rosterNumber);

    Optional<ShiftRosterAssignment> findFirstByTenantIdAndWarehouseIdAndOperatorIdAndStatusInOrderByCreatedAtDesc(
            String tenantId, String warehouseId, String operatorId, List<String> activeStatuses);
}