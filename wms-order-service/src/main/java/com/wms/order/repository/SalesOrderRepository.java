package com.wms.order.repository;

import com.wms.order.model.SalesOrder;
import org.springframework.data.mongodb.repository.MongoRepository;
import java.util.List;
import java.util.Optional;

public interface SalesOrderRepository extends MongoRepository<SalesOrder, String> {
    List<SalesOrder> findByTenantId(String tenantId);
    Optional<SalesOrder> findByIdAndTenantId(String id, String tenantId);
}
