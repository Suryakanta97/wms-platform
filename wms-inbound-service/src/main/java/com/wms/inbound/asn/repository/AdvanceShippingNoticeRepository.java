package com.wms.inbound.asn.repository;

import com.wms.inbound.asn.model.AdvanceShippingNotice;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface AdvanceShippingNoticeRepository extends MongoRepository<AdvanceShippingNotice, String> {

    List<AdvanceShippingNotice> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<AdvanceShippingNotice> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    List<AdvanceShippingNotice> findByTenantIdAndWarehouseIdAndPoNumber(
            String tenantId, String warehouseId, String poNumber);

    Optional<AdvanceShippingNotice> findByTenantIdAndWarehouseIdAndAsnNumber(
            String tenantId, String warehouseId, String asnNumber);
}