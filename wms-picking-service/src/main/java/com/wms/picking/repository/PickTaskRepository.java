package com.wms.picking.repository;

import com.wms.picking.model.PickTask;
import org.springframework.data.mongodb.repository.MongoRepository;
import java.util.List;
import java.util.Optional;

public interface PickTaskRepository extends MongoRepository<PickTask, String> {
    List<PickTask> findByTenantId(String tenantId);
    Optional<PickTask> findByIdAndTenantId(String id, String tenantId);
}
