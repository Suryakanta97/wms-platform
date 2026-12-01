package com.wms.shipping.loading.repository;

import com.wms.shipping.loading.model.LoadingVerificationSession;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface LoadingVerificationRepository extends MongoRepository<LoadingVerificationSession, String> {

    List<LoadingVerificationSession> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<LoadingVerificationSession> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    Optional<LoadingVerificationSession> findByTenantIdAndWarehouseIdAndVerificationNumber(
            String tenantId, String warehouseId, String verificationNumber);

    Optional<LoadingVerificationSession> findFirstByTenantIdAndWarehouseIdAndLoadNumberAndStatusInOrderByCreatedAtDesc(
            String tenantId, String warehouseId, String loadNumber, List<String> activeStatuses);
}