package com.wms.shipping.edi.repository;

import com.wms.shipping.edi.model.TradingPartnerCarrierProfile;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface TradingPartnerCarrierProfileRepository extends MongoRepository<TradingPartnerCarrierProfile, String> {

    List<TradingPartnerCarrierProfile> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<TradingPartnerCarrierProfile> findByTenantIdAndWarehouseIdAndActiveTrue(String tenantId, String warehouseId);

    Optional<TradingPartnerCarrierProfile> findByTenantIdAndWarehouseIdAndPartnerCode(
            String tenantId, String warehouseId, String partnerCode);
}