package com.wms.inventory.stocktake.repository;

import com.wms.inventory.stocktake.model.StockTakeCampaign;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface StockTakeCampaignRepository extends MongoRepository<StockTakeCampaign, String> {

    List<StockTakeCampaign> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<StockTakeCampaign> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    Optional<StockTakeCampaign> findByTenantIdAndWarehouseIdAndCampaignNumber(
            String tenantId, String warehouseId, String campaignNumber);
}