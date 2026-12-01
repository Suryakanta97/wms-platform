package com.wms.order.wave.repository;

import com.wms.order.wave.model.PickWave;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface PickWaveRepository extends MongoRepository<PickWave, String> {

    List<PickWave> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<PickWave> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    Optional<PickWave> findByTenantIdAndWarehouseIdAndWaveNumber(
            String tenantId, String warehouseId, String waveNumber);
}