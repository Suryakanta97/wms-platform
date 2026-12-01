package com.wms.shipping.edi.repository;

import com.wms.shipping.edi.model.EdiTransactionEnvelope;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface EdiTransactionEnvelopeRepository extends MongoRepository<EdiTransactionEnvelope, String> {

    List<EdiTransactionEnvelope> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<EdiTransactionEnvelope> findByTenantIdAndWarehouseIdAndTransactionSetCode(
            String tenantId, String warehouseId, String transactionSetCode);

    List<EdiTransactionEnvelope> findByTenantIdAndWarehouseIdAndReferenceDocumentNumber(
            String tenantId, String warehouseId, String referenceDocumentNumber);

    Optional<EdiTransactionEnvelope> findByTenantIdAndWarehouseIdAndInterchangeNumber(
            String tenantId, String warehouseId, String interchangeNumber);
}