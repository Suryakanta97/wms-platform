package com.wms.putaway.repository;

import com.wms.putaway.model.PutawayTask;
import org.springframework.data.mongodb.repository.MongoRepository;
import java.util.List;
import java.util.Optional;

public interface PutawayTaskRepository extends MongoRepository<PutawayTask, String> {
    List<PutawayTask> findByTenantId(String tenantId);
    Optional<PutawayTask> findByIdAndTenantId(String id, String tenantId);
}
