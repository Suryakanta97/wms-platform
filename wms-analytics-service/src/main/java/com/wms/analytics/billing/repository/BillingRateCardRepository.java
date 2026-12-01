package com.wms.analytics.billing.repository;

import com.wms.analytics.billing.model.BillingRateCard;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface BillingRateCardRepository extends MongoRepository<BillingRateCard, String> {

    List<BillingRateCard> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<BillingRateCard> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    Optional<BillingRateCard> findByTenantIdAndWarehouseIdAndRateCardCode(
            String tenantId, String warehouseId, String rateCardCode);
}