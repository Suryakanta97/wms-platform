package com.wms.shipping.repository;

import com.wms.shipping.model.Shipment;
import org.springframework.data.mongodb.repository.MongoRepository;
import java.util.List;
import java.util.Optional;

public interface ShipmentRepository extends MongoRepository<Shipment, String> {
    List<Shipment> findByTenantId(String tenantId);
    Optional<Shipment> findByIdAndTenantId(String id, String tenantId);
}
