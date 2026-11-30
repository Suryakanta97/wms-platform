package com.wms.catalog.repository;

import com.wms.catalog.model.BusinessPartner;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface BusinessPartnerRepository extends MongoRepository<BusinessPartner, String> {
    List<BusinessPartner> findByTenantIdAndPartnerType(String tenantId, String partnerType);
    Optional<BusinessPartner> findByTenantIdAndPartnerTypeAndPartnerCode(
            String tenantId, String partnerType, String partnerCode);
}