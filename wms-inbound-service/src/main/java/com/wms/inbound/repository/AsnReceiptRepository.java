package com.wms.inbound.repository;

import com.wms.inbound.model.AsnReceipt;
import org.springframework.data.mongodb.repository.MongoRepository;
import java.util.List;
import java.util.Optional;

public interface AsnReceiptRepository extends MongoRepository<AsnReceipt, String> {
    List<AsnReceipt> findByTenantId(String tenantId);
    Optional<AsnReceipt> findByIdAndTenantId(String id, String tenantId);
}
