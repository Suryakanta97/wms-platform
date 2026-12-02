package com.wms.order.orchestration.repository;

import com.wms.order.orchestration.model.WaveBuildExecutionRecord;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface WaveBuildExecutionRepository extends MongoRepository<WaveBuildExecutionRecord, String> {

    List<WaveBuildExecutionRecord> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    Optional<WaveBuildExecutionRecord> findByTenantIdAndWarehouseIdAndWaveNumber(
            String tenantId, String warehouseId, String waveNumber);
}