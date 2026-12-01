package com.wms.inventory.stocktake.repository;

import com.wms.inventory.stocktake.model.StockTakeZoneSheet;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface StockTakeZoneSheetRepository extends MongoRepository<StockTakeZoneSheet, String> {

    List<StockTakeZoneSheet> findByTenantIdAndWarehouseIdAndCampaignNumber(
            String tenantId, String warehouseId, String campaignNumber);

    Optional<StockTakeZoneSheet> findByTenantIdAndWarehouseIdAndSheetNumber(
            String tenantId, String warehouseId, String sheetNumber);
}